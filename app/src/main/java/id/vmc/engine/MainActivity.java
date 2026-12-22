package id.vmc.engine;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Color;
import android.media.projection.MediaProjectionManager;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.provider.Settings;
import android.text.InputType;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final int CAPTURE = 1, CAMERA = 2, TABLES = 3;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile Stockfish running;
    private volatile boolean closed;
    private final List<View> operations = new ArrayList<>();
    private Position position = new Position(Position.START, Collections.emptyList());
    private String moves = "", timeline = "", arrow;
    private int selected = -1;
    private boolean busy, assistWhite = true, blackBelow;
    private BoardView board;
    private TextView opening, result;
    private EditText input;
    private Spinner speed, alternatives;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(0xff091525);
        page.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(14), insets.getSystemWindowInsetTop() + dp(8), dp(14),
                    insets.getSystemWindowInsetBottom() + dp(18));
            return insets;
        });
        scroll.addView(page);
        setContentView(scroll);
        LinearLayout header = new LinearLayout(this);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.logo);
        header.addView(logo, new LinearLayout.LayoutParams(dp(48), dp(48)));
        TextView name = label("VMC ENGINE", 25);
        name.setTextColor(0xff88f2de);
        header.addView(name);
        page.addView(header);
        opening = label("Posisi awal", 15);
        page.addView(opening);
        board = new BoardView(this, this::square);
        page.addView(board, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout navigation = row(page);
        action(navigation, "↶", "Langkah sebelumnya", () -> step(-1));
        action(navigation, "↷", "Langkah berikutnya", () -> step(1));
        action(navigation, "Balik", "Balik papan", board::flip);
        action(navigation, "Replay", "Riwayat partai", this::replay);
        input = new EditText(this);
        input.setHint("Langkah UCI · e2e4 e7e5");
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setSingleLine(true);
        page.addView(input);
        LinearLayout settings = row(page);
        speed = spinner(settings, EngineSettings.MODES, EngineSettings.prefs(this).getInt("speed", 1));
        alternatives = spinner(settings, new String[]{"1 variasi", "2 variasi", "3 variasi"}, 1);
        LinearLayout controls = row(page);
        action(controls, "Analisis", "Analisis posisi dengan Stockfish", this::manual);
        action(controls, "Uji langkah", "Evaluasi kemungkinan blunder", this::shield);
        action(controls, "Mesin", "Pengaturan Stockfish", this::settings);
        LinearLayout sources = row(page);
        action(sources, "Layar", "Pengenalan papan layar", () -> vision(false));
        action(sources, "Kamera", "Pengenalan papan fisik", () -> vision(true));
        action(sources, "Syzygy", "Kelola tablebase", this::tables);
        result = label("", 16);
        result.setTextIsSelectable(true);
        result.setPadding(0, dp(8), 0, dp(12));
        page.addView(result);
        String restored = state == null ? "" : state.getString("moves", "");
        if (restored.isEmpty()) analyze("", "", null, false);
        else analyze(restored, restored, null, true);
    }

    private int dp(int amount) { return Math.round(amount * getResources().getDisplayMetrics().density); }

    private TextView label(String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(0xfff7edf2);
        return view;
    }

    private LinearLayout row(LinearLayout page) {
        LinearLayout row = new LinearLayout(this);
        page.addView(row, new LinearLayout.LayoutParams(-1,-2));
        return row;
    }

    private void action(LinearLayout row, String title, String description, Runnable action) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextSize(12);
        boolean capture = title.equals("Layar");
        button.setTextColor(capture ? 0xff062625 : 0xffe1edf9);
        android.graphics.drawable.GradientDrawable surface = new android.graphics.drawable.GradientDrawable();
        surface.setColor(capture ? 0xff7debd6 : 0xff192d45);
        surface.setCornerRadius(dp(12));
        button.setBackground(new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(0x335abcae), surface, null));
        button.setMinWidth(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setContentDescription(description);
        button.setOnClickListener(view -> action.run());
        LinearLayout.LayoutParams chip = new LinearLayout.LayoutParams(0, dp(46), 1);
        chip.setMargins(dp(3), dp(4), dp(3), dp(4));
        row.addView(button, chip);
        operations.add(button);
    }

    private Spinner spinner(LinearLayout row, String[] items, int current) {
        Spinner spinner = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, items);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinner.setAdapter(adapter);
        spinner.setSelection(current);
        row.addView(spinner, new LinearLayout.LayoutParams(0, -2, 1));
        return spinner;
    }

    private void square(int square) {
        if (busy) return;
        if (selected >= 0 && selected != square) {
            String prefix = Position.name(selected) + Position.name(square);
            List<String> legal = new ArrayList<>();
            for (String move : position.legal) if (move.startsWith(prefix)) legal.add(move);
            if (legal.size() == 1) { play(legal.get(0)); return; }
            if (legal.size() > 1) {
                String[] names = new String[legal.size()];
                for (int i = 0; i < legal.size(); i++) names[i] = AnalysisText.piece(legal.get(i).charAt(4));
                new AlertDialog.Builder(this).setTitle("Promosi pion").setItems(names,
                        (dialog, index) -> play(legal.get(index))).show();
                return;
            }
        }
        selected = square == selected || position.board[square] == 0
                || Character.isUpperCase(position.board[square]) != position.white ? -1 : square;
        board.state(position, selected, arrow);
    }

    private void play(String move) {
        String next = join(moves, move);
        analyze(next, next, null, false);
    }

    private static String join(String prefix, String move) { return prefix.isEmpty() ? move : prefix + " " + move; }

    private void manual() {
        String value = input.getText().toString().trim().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        if (value.length() > 6000) { result.setText("Urutan langkah terlalu panjang."); return; }
        analyze(value, value, null, true);
    }

    private void shield() {
        if (position.legal.isEmpty()) return;
        EditText trial = new EditText(this);
        trial.setSingleLine(true);
        trial.setHint("Contoh e2e4");
        new AlertDialog.Builder(this).setTitle("Uji langkah dari posisi ini").setView(trial)
                .setNegativeButton("Batal", null).setPositiveButton("Uji", (dialog, button) -> {
                    String move = trial.getText().toString().trim().toLowerCase(Locale.ROOT);
                    if (!position.legal.contains(move)) result.setText("Langkah ini ilegal pada posisi sekarang.");
                    else analyze(moves, timeline, move, false);
                }).show();
    }

    private void step(int direction) {
        String[] entries = timeline.isEmpty() ? new String[0] : timeline.split(" ");
        int current = moves.isEmpty() ? 0 : moves.split(" ").length;
        int next = current + direction;
        if (next < 0 || next > entries.length) return;
        analyze(String.join(" ", Arrays.copyOf(entries, next)), timeline, null, false);
    }

    private void replay() {
        List<String> entries = Replay.load(this);
        String legacy = getPreferences(0).getString("history", "");
        if (entries.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Replay").setMessage(legacy.isEmpty()
                    ? "Belum ada partai tersimpan." : legacy).setPositiveButton("Tutup", null).show();
            return;
        }
        String[] titles = new String[entries.size()];
        for (int i = 0; i < entries.size(); i++) {
            String[] entry = entries.get(i).split("\n", 2);
            String preview = entry[1].length() > 38 ? entry[1].substring(0, 38) + "…" : entry[1];
            titles[i] = entry[0] + " · " + preview;
        }
        new AlertDialog.Builder(this).setTitle("Replay").setItems(titles,
                (dialog, index) -> {
                    String saved = entries.get(index).split("\n", 2)[1];
                    analyze("", saved, null, false);
                }).show();
    }

    private void analyze(String target, String history, String trial, boolean validate) {
        if (busy) return;
        int mode = speed.getSelectedItemPosition();
        int milliseconds = EngineSettings.TIMES[mode], count = alternatives.getSelectedItemPosition()+1;
        EngineSettings.prefs(this).edit().putInt("speed", mode).apply();
        lock(true, "Menghitung dengan Stockfish 19…");
        worker.execute(() -> {
            try (Stockfish fish = EngineSettings.open(this)) {
                running = fish;
                if (closed) return;
                if (validate && !target.isEmpty()) {
                    String prefix = "";
                    for (String move : target.split(" ")) {
                        if (!Stockfish.MOVE.matcher(move).matches() || !fish.position(prefix).legal.contains(move)) {
                            throw new IllegalArgumentException("Langkah ilegal atau format keliru: " + move);
                        }
                        prefix = join(prefix, move);
                    }
                }
                Position snapshot = fish.position(target);
                Stockfish.Analysis analysis = fish.analyze(milliseconds, count);
                String text = describe(snapshot, analysis);
                if (trial != null) {
                    fish.position(join(target, trial));
                    Stockfish.Analysis evaluated = fish.analyze(milliseconds, 1);
                    text += "\n\nUji " + trial + "\n" + compare(analysis.lines.get(1), evaluated.lines.get(1), evaluated.best);
                }
                final String display = text;
                runOnUiThread(() -> {
                    if (closed) return;
                    moves = target;
                    timeline = history;
                    position = snapshot;
                    arrow = analysis.best;
                    selected = -1;
                    opening.setText((snapshot.white ? "Putih" : "Hitam") + " bergerak · " + AnalysisText.opening(target));
                    input.setText(target);
                    board.state(position, selected, arrow);
                    if (!history.isEmpty()) Replay.save(this, history, "Analisis");
                    lock(false, display);
                });
            } catch (Exception error) {
                runOnUiThread(() -> { if (!closed) lock(false, error.getMessage()); });
            } finally {
                running = null;
            }
        });
    }

    private String describe(Position snapshot, Stockfish.Analysis analysis) {
        if (analysis.best == null) {
            Stockfish.Line terminal = analysis.lines.get(1);
            return terminal != null && terminal.mate ? "Skakmat." : "Tidak ada langkah legal.";
        }
        StringBuilder text = new StringBuilder("Langkah terbaik  ").append(analysis.best)
                .append("\n").append(AnalysisText.explain(snapshot, analysis.best));
        for (Map.Entry<Integer, Stockfish.Line> item : analysis.lines.entrySet()) {
            Stockfish.Line line = item.getValue();
            text.append("\n\n").append(item.getKey()).append(". ").append(line.value())
                    .append(" · kedalaman ").append(line.depth).append("\n").append(line.pv);
        }
        Stockfish.Line line = analysis.lines.get(1);
        if (line != null) {
            String[] pv = line.pv.split(" ");
            if (pv.length > 1 && Stockfish.MOVE.matcher(pv[1]).matches()) {
                char[] next = snapshot.after(pv[0]);
                char victim = next[Position.square(pv[1].substring(2))];
                text.append("\n\nRespons terkuat yang diproyeksikan  ").append(pv[1]);
                if (victim != 0) text.append(" · mengancam ").append(AnalysisText.piece(victim));
            }
        }
        if (analysis.tableHits > 0) text.append("\n\nSyzygy · ").append(analysis.tableHits).append(" probe");
        return text.toString();
    }

    private String compare(Stockfish.Line before, Stockfish.Line after, String reply) {
        if (before == null || after == null) return "Evaluasi pembanding belum tersedia.";
        if (after.mate) {
            if (after.score > 0 && !(before.mate && before.score < 0)) return "Blunder · lawan punya skakmat dalam " + after.score + ".";
            if (after.score == 0) return "Langkah ini menghasilkan skakmat.";
            return after.score < 0 ? "Langkah ini mempertahankan skakmat paksa." : "Lawan punya skakmat paksa.";
        }
        if (before.mate) return before.score > 0 ? "Peluang skakmat paksa hilang dari evaluasi."
                : "Skakmat lawan belum terlihat setelah langkah uji.";
        float loss = (before.score + after.score) / 100f;
        String rating = loss >= 2 ? "Blunder" : loss >= 1 ? "Kesalahan" : loss >= .45f ? "Kurang akurat" : "Setara dalam pencarian ini";
        return String.format(Locale.US, "%s · selisih evaluasi %.2f pion", rating, loss)
                + (reply == null ? "" : "\nBalasan engine  " + reply);
    }

    private void lock(boolean state, String message) {
        busy = state;
        for (View operation : operations) operation.setEnabled(!state);
        result.setText(message);
    }

    private void settings() {
        SharedPreferences prefs = EngineSettings.prefs(this);
        LinearLayout dialog = new LinearLayout(this);
        dialog.setOrientation(LinearLayout.VERTICAL);
        int[] hashSizes = {16, 32, 64, 128};
        Spinner threads = spinner(row(dialog), new String[]{"1 thread", "2 thread", "3 thread", "4 thread"},
                prefs.getInt("threads", 2)-1);
        Spinner hash = spinner(row(dialog), new String[]{"16 MB hash", "32 MB hash", "64 MB hash", "128 MB hash"},
                Math.max(0, Arrays.binarySearch(hashSizes, prefs.getInt("hash", 32))));
        new AlertDialog.Builder(this).setTitle("Pengaturan mesin").setView(dialog).setNegativeButton("Batal", null)
                .setPositiveButton("Simpan", (d,b) -> prefs.edit()
                        .putInt("threads", threads.getSelectedItemPosition()+1)
                        .putInt("hash", hashSizes[hash.getSelectedItemPosition()]).apply()).show();
    }

    private void vision(boolean camera) {
        LinearLayout options = new LinearLayout(this);
        options.setOrientation(LinearLayout.VERTICAL);
        options.setPadding(dp(16), 0, dp(16), 0);
        TextView guide = label("Untuk latihan, lawan bot, atau sesi dengan izin engine. Mulai dari posisi awal. Mode layar mengikuti warna bidak di bawah. Jaga sudut papan tetap dan pastikan panel berada di luar papan.", 14);
        options.addView(guide);
        CheckBox side = new CheckBox(this);
        side.setText("Beri saran untuk Putih");
        side.setChecked(assistWhite);
        if (camera) options.addView(side);
        CheckBox orientation = new CheckBox(this);
        orientation.setText("Papan menampilkan Hitam di bawah");
        orientation.setChecked(blackBelow);
        if (camera) options.addView(orientation);
        new AlertDialog.Builder(this).setTitle(camera ? "VMC Optical" : "VMC Vision").setView(options)
                .setNegativeButton("Batal", null).setPositiveButton("Mulai", (dialog, id) -> {
                    assistWhite = side.isChecked();
                    blackBelow = orientation.isChecked();
                    if (camera) {
                        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) openCamera();
                        else requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA);
                    } else if (!Settings.canDrawOverlays(this)) {
                        result.setText("Berikan izin tampil di atas aplikasi lain, lalu tekan Layar kembali.");
                        startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:" + getPackageName())));
                    } else {
                        stopService(new Intent(this, ScreenService.class));
                        result.setText("Pilih Seluruh layar agar koordinat papan tepat. Buka papan awal, geser panel keluar papan, lalu tekan Kalibrasi.");
                        MediaProjectionManager manager = getSystemService(MediaProjectionManager.class);
                        Intent capture = android.os.Build.VERSION.SDK_INT >= 34
                                ? manager.createScreenCaptureIntent(android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
                                : manager.createScreenCaptureIntent();
                        startActivityForResult(capture, CAPTURE);
                    }
                }).show();
    }

    private void openCamera() { startActivity(visualIntent(CameraActivity.class)); }

    private Intent visualIntent(Class<?> target) {
        return new Intent(this, target).putExtra("white", assistWhite).putExtra("flipped", blackBelow);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(request, permissions, grants);
        if (request == CAMERA && grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) openCamera();
    }

    private void tables() {
        File[] existing = EngineSettings.tables(this).listFiles();
        new AlertDialog.Builder(this).setTitle("Syzygy lokal")
                .setMessage((existing == null ? 0 : existing.length) + " berkas tersimpan. Pilih .rtbw dan .rtbz untuk material yang ingin dianalisis.")
                .setNegativeButton("Tutup", null).setPositiveButton("Impor", (d,b) ->
                        startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
                                .setType("*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true), TABLES)).show();
    }

    @Override protected void onActivityResult(int request, int code, Intent data) {
        super.onActivityResult(request, code, data);
        if (code != RESULT_OK || data == null) return;
        if (request == CAPTURE) {
            startForegroundService(visualIntent(ScreenService.class).putExtra("permission", data));
            moveTaskToBack(true);
        } else if (request == TABLES) {
            ArrayList<Uri> uris = new ArrayList<>();
            if (data.getClipData() != null) {
                for (int i = 0; i < data.getClipData().getItemCount(); i++) uris.add(data.getClipData().getItemAt(i).getUri());
            } else if (data.getData() != null) uris.add(data.getData());
            lock(true, "Mengimpor tablebase…");
            worker.execute(() -> {
                int copied = 0;
                for (Uri source : uris) {
                    try { importTable(source); copied++; } catch (IOException ignored) { }
                }
                String status = copied + " / " + uris.size() + " berkas Syzygy diimpor";
                runOnUiThread(() -> { if (!closed) lock(false, status); });
            });
        }
    }

    private void importTable(Uri source) throws IOException {
        String name = "";
        try (Cursor cursor = getContentResolver().query(source, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0);
        }
        if (name == null || !name.matches("K[QRBNP]{0,5}vK[QRBNP]{0,5}\\.rtb[wz]")) throw new IOException("Nama tidak valid");
        File folder = EngineSettings.tables(this);
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Direktori gagal dibuat");
        File temporary = File.createTempFile("import-", ".part", folder);
        try (InputStream stream = getContentResolver().openInputStream(source); FileOutputStream output = new FileOutputStream(temporary)) {
            if (stream == null) throw new IOException("Berkas tidak terbuka");
            DataInputStream bytes = new DataInputStream(stream);
            int magic = bytes.readInt();
            if (magic != (name.endsWith("w") ? 0x71e8235d : 0xd7660ca5)) throw new IOException("Header Syzygy tidak valid");
            new DataOutputStream(output).writeInt(magic);
            byte[] buffer = new byte[65536];
            for (int n; (n = bytes.read(buffer)) != -1; ) output.write(buffer, 0, n);
            output.getFD().sync();
            if (temporary.length() % 64 != 16) throw new IOException("Ukuran Syzygy tidak valid");
            Files.move(temporary.toPath(), new File(folder, name).toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            temporary.delete();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("moves", moves);
    }

    @Override protected void onDestroy() {
        closed = true;
        Stockfish fish = running;
        if (fish != null) fish.close();
        worker.shutdownNow();
        super.onDestroy();
    }
}
