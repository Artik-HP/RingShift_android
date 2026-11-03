package app.ringshift.data;

/** Минимальная абстракция над SharedPreferences, чтобы логику можно было тестировать на обычной JVM. */
public interface KeyValueStore {
    String getString(String key, String def);

    boolean getBoolean(String key, boolean def);

    long getLong(String key, long def);

    int getInt(String key, int def);

    Editor edit();

    interface Editor {
        Editor putString(String key, String value);

        Editor putBoolean(String key, boolean value);

        Editor putLong(String key, long value);

        Editor putInt(String key, int value);

        Editor remove(String key);

        /** Синхронная запись: значение должно быть на диске до выхода из BroadcastReceiver. */
        void commit();
    }
}
