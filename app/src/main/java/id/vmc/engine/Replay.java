package id.vmc.engine;

import android.content.Context;
import org.json.*;
import java.util.*;

final class Replay {
    static synchronized void save(Context context, String moves, String label) {
        if (moves.isEmpty()) return;
        List<String> previous = load(context);
        JSONArray next = new JSONArray();
        next.put(label + "\n" + moves);
        for (String entry : previous) {
            if (!entry.endsWith("\n" + moves) && next.length() < 40) next.put(entry);
        }
        EngineSettings.prefs(context).edit().putString("replay", next.toString()).apply();
    }

    static synchronized List<String> load(Context context) {
        List<String> entries = new ArrayList<>();
        try {
            JSONArray data = new JSONArray(EngineSettings.prefs(context).getString("replay", "[]"));
            for (int i = 0; i < data.length(); i++) entries.add(data.getString(i));
        } catch (JSONException ignored) { }
        return entries;
    }
}
