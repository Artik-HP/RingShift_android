package app.ringshift.data;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;

/** Реализация {@link KeyValueStore} поверх SharedPreferences. */
public final class SharedPrefsStore implements KeyValueStore {
    private static final String FILE = "ringshift_state";
    private final SharedPreferences prefs;

    public SharedPrefsStore(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    @Override
    public String getString(String key, String def) {
        return prefs.getString(key, def);
    }

    @Override
    public boolean getBoolean(String key, boolean def) {
        return prefs.getBoolean(key, def);
    }

    @Override
    public long getLong(String key, long def) {
        return prefs.getLong(key, def);
    }

    @Override
    public int getInt(String key, int def) {
        return prefs.getInt(key, def);
    }

    @Override
    public Editor edit() {
        final SharedPreferences.Editor e = prefs.edit();
        return new Editor() {
            @Override
            public Editor putString(String key, String value) {
                e.putString(key, value);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                e.putBoolean(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                e.putLong(key, value);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                e.putInt(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                e.remove(key);
                return this;
            }

            @SuppressLint("ApplySharedPref") // синхронная запись нужна: BroadcastReceiver может быть остановлен сразу после
            @Override
            public void commit() {
                e.commit();
            }
        };
    }
}
