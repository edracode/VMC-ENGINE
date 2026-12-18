package id.vmc.engine;

final class AnalysisText {
    private static final String[][] OPENINGS = {
        {"e2e4", "B00 · King's Pawn"},
        {"d2d4", "A40 · Queen's Pawn"},
        {"c2c4", "A10 · English Opening"},
        {"g1f3", "A04 · Réti Opening"},
        {"f2f4", "A02 · Bird Opening"},
        {"b2b3", "A01 · Larsen Opening"},
        {"b1c3", "A00 · Van Geet"},
        {"e2e4 c7c5", "B20 · Sisilia"},
        {"e2e4 e7e6", "C00 · Prancis"},
        {"e2e4 c7c6", "B10 · Caro–Kann"},
        {"e2e4 d7d5", "B01 · Skandinavia"},
        {"e2e4 d7d6", "B07 · Pirc"},
        {"e2e4 g8f6", "B02 · Alekhine"},
        {"e2e4 g7g6", "B06 · Modern"},
        {"e2e4 e7e5 f2f4", "C30 · King's Gambit"},
        {"e2e4 e7e5 g1f3 b8c6 f1c4", "C50 · Italia"},
        {"e2e4 e7e5 g1f3 b8c6 f1b5", "C60 · Ruy López"},
        {"e2e4 e7e5 g1f3 b8c6 d2d4", "C44 · Scotch"},
        {"e2e4 e7e5 g1f3 g8f6", "C42 · Petrov"},
        {"e2e4 e7e5 b1c3", "C25 · Vienna"},
        {"e2e4 e7e5 d2d4", "C21 · Center Game"},
        {"e2e4 c7c5 g1f3 d7d6 d2d4 c5d4 f3d4 g8f6 b1c3 a7a6", "B90 · Najdorf"},
        {"e2e4 c7c5 c2c3", "B22 · Alapin"},
        {"e2e4 c7c5 b1c3", "B23 · Sisilia Tertutup"},
        {"e2e4 e7e6 d2d4 d7d5 e4e5", "C02 · Prancis Advance"},
        {"e2e4 c7c6 d2d4 d7d5 e4e5", "B12 · Caro–Kann Advance"},
        {"d2d4 d7d5 c2c4", "D06 · Queen's Gambit"},
        {"d2d4 d7d5 c2c4 d5c4", "D20 · Queen's Gambit Accepted"},
        {"d2d4 d7d5 c2c4 e7e6", "D30 · Queen's Gambit Declined"},
        {"d2d4 d7d5 c2c4 c7c6", "D10 · Slav"},
        {"d2d4 g8f6 c2c4 e7e6 b1c3 f8b4", "E20 · Nimzo-Indian"},
        {"d2d4 g8f6 c2c4 g7g6 b1c3 f8g7 e2e4 d7d6", "E70 · King's Indian"},
        {"d2d4 g8f6 c2c4 g7g6 b1c3 d7d5", "D80 · Grünfeld"},
        {"d2d4 g8f6 c2c4 c7c5 d4d5 b7b5", "A57 · Benko Gambit"},
        {"d2d4 f7f5", "A80 · Dutch"},
        {"d2d4 d7d5 g1f3 g8f6 c1f4", "D02 · London"},
        {"g1f3 d7d5 c2c4", "A09 · Réti"}
    };

    static String opening(String moves) {
        String title = "Di luar koleksi pembukaan";
        int longest = 0;
        for (String[] entry : OPENINGS) {
            String prefix = entry[0];
            if (prefix.length() > longest && (moves.equals(prefix) || moves.startsWith(prefix + " "))) {
                title = entry[1];
                longest = prefix.length();
            }
        }
        return moves.isEmpty() ? "Posisi awal" : title;
    }

    static String explain(Position position, String move) {
        int from = Position.square(move), to = Position.square(move.substring(2));
        char kind = Character.toLowerCase(position.board[from]);
        if (move.length() == 5) return "Promosi pion menjadi " + piece(move.charAt(4)) + ".";
        if (kind == 'k' && Math.abs(from-to) == 2) return "Rokade menggeser raja dan mengaktifkan benteng.";
        if (position.board[to] != 0) return "Menangkap " + piece(position.board[to]) + " di " + Position.name(to) + ".";
        if (kind == 'p' && from % 8 != to % 8) return "Pion menangkap en passant.";
        if ("d4 e4 d5 e5".contains(Position.name(to))) return "Menempatkan " + piece(kind) + " di petak pusat.";
        if ((kind == 'n' || kind == 'b') && (from / 8 == 0 || from / 8 == 7)) return "Mengembangkan " + piece(kind) + " dari baris belakang.";
        return "Memindahkan " + piece(kind) + " ke " + Position.name(to)
                + ". Lihat variasi utama untuk respons terbaik menurut engine.";
    }

    static String piece(char symbol) {
        switch (Character.toLowerCase(symbol)) {
            case 'p': return "pion";
            case 'n': return "kuda";
            case 'b': return "gajah";
            case 'r': return "benteng";
            case 'q': return "menteri";
            default: return "raja";
        }
    }
}
