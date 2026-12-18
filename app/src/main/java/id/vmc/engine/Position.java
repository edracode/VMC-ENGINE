package id.vmc.engine;

import java.util.Arrays;
import java.util.List;

final class Position {
    static final String START = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";
    final char[] board = new char[64];
    final String fen;
    final boolean white;
    final List<String> legal;

    Position(String fen, List<String> legal) {
        this.fen = fen;
        this.legal = legal;
        this.white = fen.split(" ")[1].equals("w");
        int i = 0;
        for (char piece : fen.split(" ")[0].toCharArray()) {
            if (piece == '/') continue;
            if (piece >= '1' && piece <= '8') i += piece - '0';
            else board[i++] = piece;
        }
    }

    static int square(String coordinate) {
        return (8 - (coordinate.charAt(1) - '0')) * 8 + coordinate.charAt(0) - 'a';
    }

    static String name(int square) {
        return "" + (char) ('a' + square % 8) + (8 - square / 8);
    }

    char[] after(String move) {
        char[] next = Arrays.copyOf(board, 64);
        int from = square(move), to = square(move.substring(2));
        char piece = next[from];
        char kind = Character.toLowerCase(piece);
        if (kind == 'p' && from % 8 != to % 8 && next[to] == 0) {
            next[from / 8 * 8 + to % 8] = 0;
        }
        if (kind == 'k' && Math.abs(from - to) == 2) {
            int rook = from / 8 * 8 + (to > from ? 7 : 0);
            next[(from + to) / 2] = next[rook];
            next[rook] = 0;
        }
        next[from] = 0;
        next[to] = move.length() == 5
                ? (white ? Character.toUpperCase(move.charAt(4)) : move.charAt(4)) : piece;
        return next;
    }
}
