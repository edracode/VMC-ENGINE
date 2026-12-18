package id.vmc.engine;

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

final class Stockfish implements AutoCloseable {
    static final Pattern MOVE = Pattern.compile("[a-h][1-8][a-h][1-8][qrbn]?");
    private static final Pattern PERFT = Pattern.compile("^(" + MOVE + "): \\d+$");
    private static final Pattern INFO = Pattern.compile(
            "\\bdepth (\\d+).*?\\bmultipv (\\d+).*?\\bscore (cp|mate) (-?\\d+)(?: (upperbound|lowerbound))?.*?\\bpv (.+)");
    private final Process process;
    private final BufferedWriter input;
    private final BlockingQueue<String> output = new LinkedBlockingQueue<>(512);
    private static final String END = "\u0000";

    static final class Line {
        final int depth, score;
        final boolean mate;
        final String pv;
        Line(int depth, int score, boolean mate, String pv) {
            this.depth = depth;
            this.score = score;
            this.mate = mate;
            this.pv = pv;
        }
        String value() {
            return mate ? (score > 0 ? "Skakmat dalam " + score
                    : score < 0 ? "Terancam mat dalam " + -score : "Skakmat")
                    : String.format(Locale.US, "%+.2f", score / 100.0);
        }
    }

    static final class Analysis {
        String best;
        int tableHits;
        final Map<Integer, Line> lines = new TreeMap<>();
    }

    Stockfish(File executable, File tables, int threads, int hash) throws Exception {
        process = new ProcessBuilder(executable.getAbsolutePath()).redirectErrorStream(true).start();
        input = new BufferedWriter(new OutputStreamWriter(process.getOutputStream()));
        Thread reader = new Thread(() -> {
            try (BufferedReader stream = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = stream.readLine()) != null) output.put(line);
            } catch (IOException ignored) {
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            } finally {
                output.offer(END);
            }
        }, "stockfish-uci");
        reader.setDaemon(true);
        reader.start();
        try {
            send("uci");
            until("uciok");
            send("setoption name Threads value " + threads);
            send("setoption name Hash value " + hash);
            if (tables.isDirectory()) send("setoption name SyzygyPath value " + tables.getAbsolutePath());
            send("isready");
            until("readyok");
        } catch (Exception error) {
            close();
            throw error;
        }
    }

    Position position(String moves) throws Exception {
        send("position startpos" + (moves.isEmpty() ? "" : " moves " + moves));
        send("d");
        send("go perft 1");
        long deadline = deadline(8_000);
        String fen = null;
        List<String> legal = new ArrayList<>();
        while (true) {
            String line = read(deadline);
            if (line.startsWith("Fen: ")) fen = line.substring(5).trim();
            Matcher match = PERFT.matcher(line);
            if (match.matches()) legal.add(match.group(1));
            if (line.startsWith("Nodes searched:")) break;
        }
        if (fen == null) throw new IOException("Stockfish tidak mengirim posisi.");
        return new Position(fen, legal);
    }

    Analysis analyze(int milliseconds, int alternatives) throws Exception {
        send("setoption name MultiPV value " + alternatives);
        send("go movetime " + milliseconds);
        long deadline = deadline(milliseconds + 10_000);
        Analysis result = new Analysis();
        while (true) {
            String line = read(deadline);
            if (line.startsWith("bestmove ")) {
                String best = line.split(" ")[1];
                result.best = MOVE.matcher(best).matches() ? best : null;
                return result;
            }
            Matcher hit = Pattern.compile("\\btbhits (\\d+)").matcher(line);
            if (hit.find()) result.tableHits = Math.max(result.tableHits, Integer.parseInt(hit.group(1)));
            Matcher info = INFO.matcher(line);
            if (info.find() && info.group(5) == null) {
                result.lines.put(Integer.parseInt(info.group(2)), new Line(Integer.parseInt(info.group(1)),
                        Integer.parseInt(info.group(4)), info.group(3).equals("mate"), info.group(6)));
            }
        }
    }

    private void send(String command) throws IOException {
        input.write(command);
        input.newLine();
        input.flush();
    }

    private void until(String goal) throws Exception {
        long deadline = deadline(10_000);
        while (!read(deadline).equals(goal)) { }
    }

    private static long deadline(int milliseconds) {
        return System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(milliseconds);
    }

    private String read(long deadline) throws Exception {
        String line = output.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        if (line == null) throw new IOException("Stockfish melewati batas waktu.");
        if (line.equals(END)) throw new IOException("Proses Stockfish berhenti.");
        return line;
    }

    @Override public void close() {
        process.destroyForcibly();
        try { input.close(); } catch (IOException ignored) { }
    }
}
