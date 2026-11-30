package dev.t1m3.qplayer.android.kmp.settings;

import android.content.Context;
import android.content.SharedPreferences;

import dev.t1m3.qplayer.settings.SettingsStore;

import java.io.IOException;
import java.util.Map;

/**
 * Android half of the settings framework: SharedPreferences under the same keys
 * the desktop writes into its JSON file. Everything else about settings — which
 * ones exist, their defaults, what they do, how they're rendered — lives in
 * {@code player-core}'s {@code dev.t1m3.qplayer.settings}.
 */
public final class PrefsSettingsStore implements SettingsStore {

    private final SharedPreferences prefs;

    public PrefsSettingsStore(Context ctx) {
        this.prefs = ctx.getSharedPreferences("qplayer.settings", Context.MODE_PRIVATE);
    }

    @Override
    public boolean getBool(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    @Override
    public int getInt(String key, int def) {
        return prefs.getInt(key, def);
    }

    @Override
    public String getString(String key, String def) {
        return prefs.getString(key, def);
    }

    @Override
    public boolean has(String key) {
        return prefs.contains(key);
    }

    @Override
    public void putBool(String key, boolean value) {
        prefs.edit().putBoolean(key, value).apply();
    }

    @Override
    public void putInt(String key, int value) {
        prefs.edit().putInt(key, value).apply();
    }

    @Override
    public void putString(String key, String value) {
        prefs.edit().putString(key, value).apply();
    }

    @Override
    public void putBatch(Map<String, Object> values) throws IOException {
        // SharedPreferences commit publishes to memory before checking the disk result.
        // Keep the previous values so a failed write leaves this process unchanged.
        Map<String, ?> previous = prefs.getAll();
        SharedPreferences.Editor editor = prefs.edit();
        values.forEach((key, value) -> put(editor, key, value));
        if (editor.commit()) return;
        SharedPreferences.Editor restore = prefs.edit();
        values.keySet().forEach(key -> put(restore, key, previous.get(key)));
        restore.apply();
        throw new IOException("Could not commit settings");
    }

    private static void put(SharedPreferences.Editor editor, String key, Object value) {
        if (value == null) editor.remove(key);
        else if (value instanceof Boolean b) editor.putBoolean(key, b);
        else if (value instanceof Integer n) editor.putInt(key, n);
        else editor.putString(key, (String) value);
    }
}
