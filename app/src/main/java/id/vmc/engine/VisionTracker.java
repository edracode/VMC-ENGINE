package id.vmc.engine;

import android.graphics.*;
import java.util.*;

final class VisionTracker implements AutoCloseable {
    interface Listener {
        void show(String message);
        default void calibrated(boolean blackBelow) {}
        default void move(String message, Position position, String recommendation) { show(message); }
    }
    private static final int CELL = 24;
    private final Matrix transform = new Matrix();
    private final Bitmap sample = Bitmap.createBitmap(CELL * 8, CELL * 8, Bitmap.Config.ARGB_8888);
    private final int[] pixels = new int[CELL * CELL * 64];
    private final Canvas canvas = new Canvas(sample);
    private final Listener listener;
    private boolean flipped;
    private final boolean automatic;
    private boolean assistWhite;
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
    private float[][] verifiedFrame;
    private float[][] failedFrame;
    private int attempts;
    private boolean turnRequested;

    void requestTurnCheck() {
        turnRequested = true;
        attempts = 0;
        failedFrame = null;
        lastRecovery = 0;
        needsRecommendation = true;
    }
    private boolean stableFrame;

    VisionTracker(Stockfish fish, float[] corners, boolean flipped, boolean assistWhite, int time,
                  Listener listener) {
        this(fish, corners, flipped, assistWhite, false, time, listener);
    }
    VisionTracker(Stockfish fish, float[] corners, boolean flipped, boolean assistWhite, boolean automatic,
                  int time, Listener listener) {
        this.automatic = automatic;
        this.fish = fish;
        this.flipped = flipped;
        this.assistWhite = assistWhite;
        this.time = time;
        this.listener = listener;
        reframe(corners);
    }

    boolean hasPosition() { return model != null; }
    boolean isSynchronized() { return model != null && !stale && !needsRecommendation; }

    void reframe(float[] corners) {
        float side = 8 * CELL;
        if (!transform.setPolyToPoly(corners, 0, new float[]{0, 0, side, 0, side, side, 0, side}, 0, 4)) {
            throw new IllegalArgumentException("Keempat sudut papan tidak membentuk bidang yang valid.");
        }
        previousFrame = null;
        pending = null;
        lastRecovery = 0;
        failedFrame = null;
        attempts = 0;
        needsRecommendation = true;
    }

    void frame(Bitmap bitmap) throws Exception {
        float[][] raw = features(bitmap);
        long now = android.os.SystemClock.elapsedRealtime();
        stableFrame = previousFrame != null && frameDelta(previousFrame, raw) < .012f;
        previousFrame = raw;
        if (model == null) {
            if (!stableFrame) return;
            if (automatic) {
                float difference = brightness(raw, 48) - brightness(raw, 0);
                if (!Float.isFinite(difference) || Math.abs(difference) < .075f) {
                    listener.show("Warna belum terbaca. Pilih Putih atau Hitam pada panel.");
                    return;
                }
                flipped = difference < 0;
                assistWhite = !flipped;
            }
            float[][] detected = orient(raw);
            if (failedFrame != null && VisionModel.changedSquares(failedFrame, detected) == 0) return;
            Position start = fish.position("");
            String opening = opening(detected, start);
            if (opening == null) {
                failedFrame = detected;
                listener.show("Pembukaan belum terbaca. Pastikan empat sudut tepat pada tepi petak.");
                return;
            }
            current = opening.isEmpty() ? start : fish.position(opening);
            history = opening;
            failedFrame = null;
            model = new VisionModel(detected, current.board);
            verifiedFrame = detected;
            listener.calibrated(flipped);
            recommend();
            return;
        }

        float[][] detected = orient(raw);
        float[][] distances = model.distances(detected);
        int mismatch = VisionModel.mismatch(distances, current.board);
        boolean unchanged = verifiedFrame != null && VisionModel.changedSquares(verifiedFrame, detected) == 0;
        String move = unchanged ? null : model.matchDistances(distances, current);
        if (!unchanged && move == null && verifiedFrame != null) {
            move = model.matchChanges(verifiedFrame, detected, distances, current);
            if (move == null) move = model.matchQuietMove(verifiedFrame, detected, current);
        }
        if (unchanged) mismatch = 0;
        boolean unresolved = !unchanged && (mismatch >= 2
                || (verifiedFrame != null && VisionModel.changedSquares(verifiedFrame, detected) >= 2));
        if (unresolved || move != null) {
            if (!stale) listener.show("Menyinkronkan papan…");
            stale = true;
        }
        if (!stableFrame) {
            pending = null;
            return;
        }
        if (failedFrame != null && VisionModel.changedSquares(failedFrame, detected) > 0) {
            attempts = 0;
            failedFrame = null;
        }
        if (move == null && unresolved && attempts < 2 && now - lastRecovery >= 750) {
            lastRecovery = now;
            attempts++;
            failedFrame = detected;
            move = model.recoverSingleMove(verifiedFrame, detected, distances, current);
            if (move == null) move = recover(distances);
        }
        if (move == null) {
            pending = null;
            if (unresolved) {
                listener.show(attempts < 2 ? "Memeriksa perubahan papan…" :
                        "Posisi belum cocok dengan riwayat langkah. Coba cek ulang giliran.");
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
        verifiedFrame = detected;
        failedFrame = null;
        attempts = 0;
        pending = null;
        needsRecommendation = true;
    }

    private String recover(float[][] distances) throws Exception {
        List<String> first = new ArrayList<>(current.legal);
        first.sort(Comparator.comparingDouble(move -> VisionModel.cost(distances, current.after(move))));
        String best = null;
        float score = VisionModel.cost(distances, current.board), second = Float.MAX_VALUE;
        for (String move : first.subList(0, Math.min(10, first.size()))) {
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
        if (best == null) {
            for (String firstMove : first.subList(0, Math.min(4, first.size()))) {
                Position intermediate = fish.position(append(history, firstMove));
                List<String> replies = new ArrayList<>(intermediate.legal);
                replies.sort(Comparator.comparingDouble(move -> VisionModel.cost(distances, intermediate.after(move))));
                for (String reply : replies.subList(0, Math.min(3, replies.size()))) {
                    String prefix = firstMove + " " + reply;
                    Position afterReply = fish.position(append(history, prefix));
                    for (String move : afterReply.legal) {
                        char[] board = afterReply.after(move);
                        if (VisionModel.mismatch(distances, board) != 0) continue;
                        float candidate = VisionModel.cost(distances, board);
                        if (candidate < score) {
                            second = score;
                            score = candidate;
                            best = prefix + " " + move;
                        } else {
                            second = Math.min(second, candidate);
                        }
                    }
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

    private float[][] orient(float[][] raw) {
        if (!flipped) return raw;
        float[][] result = new float[64][];
        for (int i = 0; i < 64; i++) result[i] = raw[63-i];
        return result;
    }

    private static float brightness(float[][] frame, int edge) {
        float mask = 0, light = 0;
        for (int i = edge; i < edge + 16; i++) {
            for (int j = 0; j < frame[i].length; j += 2) {
                if (frame[i][j] < .40f) continue;
                mask += frame[i][j];
                light += frame[i][j+1];
            }
        }
        return mask > 12 ? light / mask : Float.NaN;
    }

    private static boolean matches(boolean[] occupied, char[] board) {
        for (int i = 0; i < 64; i++) {
            if (occupied[i] != (board[i] != 0)) return false;
        }
        return true;
    }

    private String opening(float[][] frame, Position start) throws Exception {
        float[] weights = new float[64];
        for (int i = 0; i < 64; i++) {
            for (int j = 0; j < frame[i].length; j += 2) weights[i] += frame[i][j];
        }
        float[] ranked = weights.clone();
        Arrays.sort(ranked);
        if (ranked[32] - ranked[31] < .6f || ranked[32] < 1.5f) return null;
        boolean[] occupied = new boolean[64];
        for (int i = 0; i < 64; i++) occupied[i] = weights[i] >= ranked[32];
        if (matches(occupied, start.board)) return "";
        for (int depth = 1; depth <= 3; depth++) {
            if (occupancyDifference(occupied, start.board) > 2 * depth) continue;
            Map<String, String> matches = new LinkedHashMap<>();
            openingCandidates(occupied, start, "", depth, matches);
            if (matches.size() == 1) return matches.values().iterator().next();
            if (matches.size() > 1) return null;
        }
        return null;
    }

    private void openingCandidates(boolean[] occupied, Position position, String prefix, int depth,
                                   Map<String, String> matches) throws Exception {
        for (String move : position.legal) {
            char[] board = position.after(move);
            if (occupancyDifference(occupied, board) > 2 * (depth - 1)) continue;
            String line = append(prefix, move);
            if (depth == 1) matches.putIfAbsent(new String(board), line);
            else openingCandidates(occupied, fish.position(line), line, depth - 1, matches);
            if (matches.size() > 1) return;
        }
    }

    private static int occupancyDifference(boolean[] occupied, char[] board) {
        int count = 0;
        for (int i = 0; i < 64; i++) if (occupied[i] != (board[i] != 0)) count++;
        return count;
    }

    private void recommend() throws Exception {
        stale = false;
        needsRecommendation = false;
        boolean requested = turnRequested;
        turnRequested = false;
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
            listener.show(requested ? "Giliran belum cocok. Langkah terakhir lawan belum terbaca atau warna bantuan keliru." : "Menunggu langkah lawan");
        }
    }

    private float[][] features(Bitmap bitmap) {
        canvas.drawColor(Color.BLACK);
        canvas.drawBitmap(bitmap, transform, null);
        sample.getPixels(pixels, 0, CELL * 8, 0, 0, CELL * 8, CELL * 8);
        float[][] vector = new float[64][128];
        for (int i = 0; i < 64; i++) {
            int x = (i % 8) * CELL, y = (i / 8) * CELL;
            float[] v = vector[i];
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
