package id.vmc.engine;

import java.util.*;

public class CoreTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    static float[][] encode(char[] board) {
        float[][] features = new float[64][16];
        for (int i = 0; i < 64; i++) {
            if (board[i] != 0) features[i]["PNBRQKpnbrqk".indexOf(board[i])] = 1f;
        }
        return features;
    }

    public static void main(String[] args) {
        Position start = new Position(Position.START, Arrays.asList("e2e4","d2d4","e2e3"));
        check(Position.name(Position.square("g5")).equals("g5"), "coordinate round trip");
        char[] moved = start.after("e2e4");
        check(moved[Position.square("e2")] == 0 && moved[Position.square("e4")] == 'P', "pawn move");
        VisionModel model = new VisionModel(encode(start.board), start.board);
        check(model.match(encode(start.board),start) == null,"unchanged frame");
        check("e2e4".equals(model.match(encode(moved),start)),"recognized legal move");
        check(model.match(encode(start.after("e2e5")), start) == null,"reject illegal move");
        Position castle = new Position("r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1", Collections.emptyList());
        check(castle.after("e1g1")[Position.square("f1")] == 'R',"castling rook");
        Position ep = new Position("4k3/8/8/3pP3/8/8/8/4K3 w - d6 0 1", Collections.emptyList());
        check(ep.after("e5d6")[Position.square("d5")] == 0,"en passant capture");
        Position promotion = new Position("4k3/P7/8/8/8/8/8/4K3 w - - 0 1",Collections.emptyList());
        check(promotion.after("a7a8n")[0] == 'N',"underpromotion");
        check(AnalysisText.opening("d2d4 d7d5 c2c4 d5c4").contains("D20"), "longest opening prefix");
        Position berlin = new Position("r1bqkbnr/pppp1ppp/2n5/1B2p3/4P3/5N2/PPPP1PPP/RNBQK2R b KQkq - 3 3",
                Arrays.asList("g8f6", "g8e7", "g8h6"));
        float[][] before = new float[64][16], after = new float[64][16];
        char[] next = berlin.after("g8f6");
        for (int i = 0; i < 64; i++) {
            for (int j = 0; j < 16; j += 2) {
                if (berlin.board[i] != 0) before[i][j] = .8f;
                if (next[i] != 0) after[i][j] = i == Position.square("f6") ? .50f : .8f;
            }
        }
        check("g8f6".equals(model.matchQuietMove(before, after, berlin)), "highlighted Berlin move");
        check(model.matchQuietMove(before, before, berlin) == null, "unchanged frame is not a move");
        System.out.println("Core tests passed");
    }
}
