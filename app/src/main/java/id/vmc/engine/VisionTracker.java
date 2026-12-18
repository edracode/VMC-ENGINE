package id.vmc.engine;

import android.graphics.*;
import java.util.Collections;

final class VisionTracker implements AutoCloseable {
    interface Listener { void show(String message); }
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
    private int confirmations;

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
        if (model == null) {
            current = fish.position("");
            model = new VisionModel(detected, new Position(Position.START, Collections.emptyList()).board);
            recommend();
            return;
        }
        String move = model.match(detected, current);
        long now = android.os.SystemClock.elapsedRealtime();
        if (move == null || !move.equals(pending) || now - since > 3500) {
            pending = move;
            since = now;
            confirmations = 1;
            return;
        }
        if (++confirmations < 2 || now - since < 150) return;
        String next = history.isEmpty() ? move : history + " " + move;
        current = fish.position(next);
        history = next;
        pending = null;
        recommend();
    }

    private void recommend() throws Exception {
        if (current.legal.isEmpty()) {
            listener.show("Partai selesai");
        } else if (current.white == assistWhite) {
            Stockfish.Analysis result = fish.analyze(time, 1);
            Stockfish.Line line = result.lines.get(1);
            listener.show((current.white ? "PUTIH" : "HITAM") + "   "
                    + result.best.substring(0, 2) + " → " + result.best.substring(2)
                    + (line == null ? "" : "\n" + line.value() + "   ·   d" + line.depth));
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
                    float delta = 0;
                    for (int bg : corners) delta += difference(color, bg);
                    float mask = Math.min(1, Math.max(0, (delta / 4 - 0.065f) * 4));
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
