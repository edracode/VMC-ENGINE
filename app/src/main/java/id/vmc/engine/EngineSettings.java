package id.vmc.engine;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

final class EngineSettings {
    static final String[] LEVELS = {"Kilat", "Pengintai", "Taktikus", "Maestro", "Grandmaster"};
    private static final int[] LIVE_MS = {200, 350, 600, 1000, 1800};
    private static final int[] ANALYSIS_MS = {300, 650, 1300, 2600, 5200};

    static int level(Context context) {
        return Math.max(0, Math.min(LEVELS.length - 1, prefs(context).getInt("strength", 2)));
    }

    static int thinkTime(Context context, boolean live) {
        return (live ? LIVE_MS : ANALYSIS_MS)[level(context)];
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("vmc", Context.MODE_PRIVATE);
    }
    static File tables(Context context) { return new File(context.getFilesDir(), "syzygy"); }
    static Stockfish open(Context context) throws Exception {
        return new Stockfish(new File(context.getApplicationInfo().nativeLibraryDir, "libstockfish.so"),
                tables(context), prefs(context).getInt("threads", 2), prefs(context).getInt("hash", 32));
    }
}
