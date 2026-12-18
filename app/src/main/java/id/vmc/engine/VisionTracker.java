package id.vmc.engine;

import android.graphics.*;
import java.util.*;

final class VisionTracker implements AutoCloseable {
    interface Listener {
        void show(String message);
        default void move(String message, Position position, String recommendation) { show(message); }
    }
    private static final int CELL = 24;
    private final Matrix transform = new Matrix();
    private final Bitmap sample = Bitmap.createBitmap(CELL * 8, CELL * 8, Bitmap.Config.ARGB_8888);
    private final int[] pixels = new int[CELL * CELL * 64];
    private final Canvas canvas = new Canvas(sample);
    private final Listener listener;
    private final boolean flipped;
    private final boolean assistWhite;
    private final int time;
    private final Stockfish fish;
    private Position current;
    private VisionModel model;
    private String history = "", pending;
    private long since;
    String moves() { return history; }
    private boolean stale;
    private boolean needsRecommendation;
    private long lastRecovery;
    private float[][] previousFrame;
    private boolean stableFrame;

    VisionTracker(Stockfish fish, float[] corners, boolean flipped, boolean assistWhite, int time,
                  Listener listener) {
        this.fish = fish;
        this.flipped = flipped;
        this.assistWhite = assistWhite;
        this.time = time;
        this.listener = listener;
        float side = 8 * CELL;
        if (!transform.setPolyToPoly(corners, 0, new float[]{0, 0, side, 0, side, side, 0, side}, 0, 4)) {
            throw new IllegalArgumentException("Keempat sudut papan tidak membentuk bidang yang valid.");
        }
    }

    void frame(Bitmap bitmap) throws Exception {
        float[][] detected = features(bitmap);
        long now = android.os.SystemClock.elapsedRealtime();
        stableFrame = previousFrame != null && frameDelta(previousFrame, detected) < .012f;
        previousFrame = detected;
        if (model == null) {
            if (!stableFrame) return;
            current = fish.position("");
            if (!looksLikeStart(detected, current.board)) {
                listener.show("Susun posisi awal dan kalibrasi empat sudut papan.");
                return;
            }
            model = new VisionModel(detected, current.board);
            recommend();
            return;
        }

        float[][] distances = model.distances(detected);
        int mismatch = VisionModel.mismatch(distances, current.board);
        String move = model.matchDistances(distances, current);
        if (!stableFrame || mismatch >= 2 || move != null) {
            if (!stale) listener.show("Menyinkronkan papan…");
            stale = true;
        }
        if (!stableFrame) return;
        if (move == null && mismatch >= 2 && now - lastRecovery >= 750) {
            lastRecovery = now;
            move = recover(distances);
        }
        if (move == null) {
            pending = null;
            if (mismatch >= 2) {
                listener.show("Posisi belum cocok. Jika tetap muncul, mulai partai baru dan kalibrasi ulang.");
            } else if (stale || needsRecommendation) {
                recommend();
            }
            return;
        }
        if (!move.equals(pending) && !move.contains(" ")) {
            pending = move;
            since = now;
            return;
        }
        if (!move.contains(" ") && now - since < 150) return;
        history = append(history, move);
        current = fish.position(history);
        pending = null;
        needsRecommendation = true;
    }

    private String recover(float[][] distances) throws Exception {
        List<String> first = new ArrayList<>(current.legal);
        first.sort(Comparator.comparingDouble(move -> VisionModel.cost(distances, current.after(move))));
        String best = null;
        float score = VisionModel.cost(distances, current.board), second = Float.MAX_VALUE;
        for (String move : first.subList(0, Math.min(5, first.size()))) {
            Position intermediate = fish.position(append(history, move));
            for (String reply : intermediate.legal) {
                char[] board = intermediate.after(reply);
                if (VisionModel.mismatch(distances, board) > 1) continue;
                float candidate = VisionModel.cost(distances, board);
                if (candidate < score) {
                    second = score;
                    score = candidate;
                    best = move + " " + reply;
                } else {
                    second = Math.min(second, candidate);
                }
            }
        }
        fish.position(history);
        return second - score >= .012f ? best : null;
    }

    private static String append(String history, String move) {
        return history.isEmpty() ? move : history + " " + move;
    }

    private static float frameDelta(float[][] before, float[][] after) {
        float sum = 0;
        for (int i = 0; i < before.length; i++) {
            for (int j = 0; j < before[i].length; j++) sum += Math.abs(before[i][j] - after[i][j]);
        }
        return sum / (before.length * before[0].length);
    }

    private static boolean looksLikeStart(float[][] features, char[] board) {
        int occupied = 0, empty = 0;
        for (int square = 0; square < 64; square++) {
            float contrast = 0;
            for (int j = 0; j < features[square].length; j += 2) contrast += features[square][j];
            if (board[square] != 0 && contrast >= 4) occupied++;
            if (board[square] == 0 && contrast < 4) empty++;
        }
        return occupied >= 30 && empty >= 30;
    }

    private void recommend() throws Exception {
        stale = false;
        needsRecommendation = false;
        if (current.legal.isEmpty()) {
            listener.show("Partai selesai");
        } else if (current.white == assistWhite) {
            Stockfish.Analysis result = fish.analyze(time, 1);
            if (result.best == null || !current.legal.contains(result.best)) {
                listener.show("Saran belum tersedia untuk posisi ini.");
                return;
            }
            Stockfish.Line line = result.lines.get(1);
            int source = Position.square(result.best.substring(0, 2));
            String instruction = "Pindahkan " + AnalysisText.piece(current.board[source])
                    + " dari " + result.best.substring(0, 2) + " ke " + result.best.substring(2, 4);
            if (result.best.length() == 5) instruction += ", promosi ke " + AnalysisText.piece(result.best.charAt(4));
            listener.move(instruction + (line == null ? "" : "\n" + line.value()), current, result.best);
        } else {
            listener.show("Menunggu langkah lawan");
        }
    }

    private float[][] features(Bitmap bitmap) {
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(bitmap, transform, null);
        sample.getPixels(pixels, 0, CELL * 8, 0, 0, CELL * 8, CELL * 8);
        float[][] vector = new float[64][128];
        for (int i = 0; i < 64; i++) {
            int x = (i % 8) * CELL, y = (i / 8) * CELL;
            float[] v = vector[flipped ? 63 - i : i];
            int[] corners = {pixel(x + 1,y + 1), pixel(x + 22,y + 1),
                    pixel(x + 1,y + 22), pixel(x + 22,y + 22)};
            int index = 0;
            for (int j = 4; j <= 18; j += 2) {
                for (int k = 4; k <= 18; k += 2) {
                    int color = pixel(x + k, y + j);
                    float delta = 1;
                    for (int bg : corners) delta = Math.min(delta, difference(color, bg));
                    float mask = Math.min(1, Math.max(0, (delta - 0.055f) * 4));
                    v[index++] = mask;
                    v[index++] = mask * (Color.red(color) + Color.green(color)
                            + Color.blue(color)) / 765f;
                }
            }
        }
        return vector;
    }

    private int pixel(int x, int y) { return pixels[y * CELL * 8 + x]; }
    private float difference(int p, int q) {
        return (Math.abs(Color.red(p) - Color.red(q)) + Math.abs(Color.green(p) - Color.green(q))
                + Math.abs(Color.blue(p) - Color.blue(q))) / 765f;
    }

    @Override public void close() { fish.close(); sample.recycle(); }
}
