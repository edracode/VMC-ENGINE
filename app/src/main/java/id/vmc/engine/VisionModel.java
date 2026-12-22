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
        return matchDistances(distances(features), position);
    }

    String matchDistances(float[][] distances, Position position) {
        float unchanged = cost(distances, position.board);
        float best = unchanged, second = Float.MAX_VALUE;
        String winner = null;
        for (String move : position.legal) {
            float candidate = cost(distances, position.after(move));
            if (candidate < best) {
                second = best;
                best = candidate;
                winner = move;
            } else {
                second = Math.min(second, candidate);
            }
        }
        if (winner == null || unchanged - best < .013f || second - best < .006f) return null;
        return mismatch(distances, position.after(winner)) <= 1 ? winner : null;
    }

    static int changedSquares(float[][] before, float[][] after) {
        int count = 0;
        for (int i = 0; i < 64; i++) if (changed(before[i], after[i])) count++;
        return count;
    }

    private static boolean changed(float[] before, float[] after) {
        float difference = 0;
        for (int i = 0; i < before.length; i++) {
            float delta = before[i] - after[i];
            difference += delta * delta;
        }
        return difference / before.length >= .021f;
    }

    String matchChanges(float[][] before, float[][] after, float[][] distances, Position position) {
        boolean[] changed = new boolean[64];
        for (int i = 0; i < 64; i++) changed[i] = changed(before[i], after[i]);
        String winner = null;
        for (String move : position.legal) {
            char[] next = position.after(move);
            boolean matches = true;
            for (int i = 0; i < 64 && matches; i++) {
                boolean expected = next[i] != position.board[i];
                if (expected != changed[i]) matches = false;
                if (expected && (next[i] == 0
                        ? distances[i][0] >= distances[i][index(position.board[i])]
                        : distances[i][index(next[i])] >= distances[i][0])) matches = false;
            }
            if (matches) {
                if (winner != null) return null;
                winner = move;
            }
        }
        return winner;
    }

    String matchQuietMove(float[][] before, float[][] after, Position position) {
        String winner = null;
        for (String move : position.legal) {
            if (move.length() != 4) continue;
            int from = Position.square(move.substring(0, 2));
            int to = Position.square(move.substring(2));
            if (position.board[to] != 0) continue;
            char[] next = position.after(move);
            int changed = 0;
            for (int i = 0; i < 64; i++) if (next[i] != position.board[i]) changed++;
            if (changed != 2) continue;
            if (mass(before[from]) - mass(after[from]) < 2.8f
                    || mass(after[to]) - mass(before[to]) < 2.8f
                    || mass(after[from]) > 2.6f) continue;
            boolean extra = false;
            for (int i = 0; i < 64; i++) {
                if (i != from && i != to && Math.abs(mass(before[i]) - mass(after[i])) > 3.2f) {
                    extra = true;
                    break;
                }
            }
            if (extra) continue;
            if (winner != null) return null;
            winner = move;
        }
        return winner;
    }

    private static float mass(float[] features) {
        float sum = 0;
        for (int j = 0; j < features.length; j += 2) sum += features[j];
        return sum;
    }

    String recoverSingleMove(float[][] before, float[][] after, float[][] distances, Position position) {
        if (before == null) return null;
        int errors = mismatch(distances, position.board);
        String best = null;
        float score = Float.MAX_VALUE, runnerUp = Float.MAX_VALUE;
        for (String move : position.legal) {
            int from = Position.square(move.substring(0, 2)), to = Position.square(move.substring(2));
            if (mass(before[from]) - mass(after[from]) < 2.8f || mass(after[from]) > 2.6f
                    || !changed(before[to], after[to])) continue;
            char[] board = position.after(move);
            int remaining = mismatch(distances, board);
            if (remaining > 2 || errors - remaining < 2
                    || cost(distances, position.board) - cost(distances, board) < .024f) continue;
            if (distances[to][index(board[to])] >= distances[to][0]) continue;
            float candidate = cost(distances, board);
            if (candidate < score) {
                runnerUp = score;
                score = candidate;
                best = move;
            } else {
                runnerUp = Math.min(runnerUp, candidate);
            }
        }
        return runnerUp - score >= .012f ? best : null;
    }

    static int mismatch(float[][] distances, char[] board) {
        int count = 0;
        for (int i = 0; i < 64; i++) {
            float lowest = Float.MAX_VALUE;
            for (float value : distances[i]) lowest = Math.min(lowest, value);
            if (distances[i][index(board[i])] - lowest > .018f) count++;
        }
        return count;
    }

    static float cost(float[][] distances, char[] pieces) {
        float sum = 0;
        for (int i = 0; i < 64; i++) sum += distances[i][index(pieces[i])];
        return sum;
    }
}
