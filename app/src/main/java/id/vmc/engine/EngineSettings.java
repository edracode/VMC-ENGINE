package id.vmc.engine;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.File;

final class EngineSettings {
    static final int[] TIMES = {500, 2000, 5000, 15000};
    static final String[] MODES = {"Turbo · 0,5 dtk", "Balanced · 2 dtk", "Precision · 5 dtk", "Maximum · 15 dtk"};

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("vmc", Context.MODE_PRIVATE);
    }
    static File tables(Context context) { return new File(context.getFilesDir(), "syzygy"); }
    static Stockfish open(Context context) throws Exception {
        return new Stockfish(new File(context.getApplicationInfo().nativeLibraryDir, "libstockfish.so"),
                tables(context), prefs(context).getInt("threads", 2), prefs(context).getInt("hash", 32));
    }
}
