package id.vmc.engine;

import java.util.*;

/** Radial-basis classifier fitted to the board theme from the initial position. */
final class VisionModel {
    private static final String CLASSES = ".PNBRQKpnbrqk";
    private final List<float[]>[] examples;

    @SuppressWarnings("unchecked")
    VisionModel(float[][] features, char[] pieces) {
        examples = (List<float[]>[]) new List<?>[CLASSES.length()];
        for (int i = 0; i < examples.length; i++) examples[i] = new ArrayList<>();
        for (int i = 0; i < 64; i++) examples[index(pieces[i])].add(features[i]);
    }

    private static int index(char piece) { return piece == 0 ? 0 : CLASSES.indexOf(piece); }

    float[][] distances(float[][] features) {
        float[][] distances = new float[64][examples.length];
        for (int square = 0; square < 64; square++) {
            for (int c = 0; c < examples.length; c++) {
                float best = Float.MAX_VALUE;
                for (float[] sample : examples[c]) {
                    float distance = 0;
                    for (int d = 0; d < sample.length; d++) {
                        float delta = features[square][d] - sample[d];
                        distance += delta * delta;
                    }
                    best = Math.min(best, distance / sample.length);
                }
                distances[square][c] = best;
            }
        }
        return distances;
    }

    String match(float[][] features, Position position) {
        float[][] distances = distances(features);
        float unchanged = cost(distances, position.board);
        float best = unchanged, runnerUp = Float.MAX_VALUE;
        String winner = null;
        for (String move : position.legal) {
            float candidate = cost(distances, position.after(move));
            if (candidate < best) {
                runnerUp = best;
                best = candidate;
                winner = move;
            } else {
                runnerUp = Math.min(runnerUp, candidate);
            }
        }
        if (winner == null || unchanged - best < 0.013f || runnerUp - best < 0.006f) return null;
        char[] candidate = position.after(winner);
        for (int square = 0; square < 64; square++) {
            if (candidate[square] == position.board[square]) continue;
            float selected = distances[square][index(candidate[square])];
            for (float alternative : distances[square]) {
                if (selected > alternative + 0.018f) return null;
            }
        }
        return winner;
    }

    private static float cost(float[][] distances, char[] pieces) {
        float sum = 0;
        for (int i = 0; i < 64; i++) sum += distances[i][index(pieces[i])];
        return sum;
    }
}
