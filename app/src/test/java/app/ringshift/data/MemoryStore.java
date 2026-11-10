package app.ringshift.data;

import java.util.HashMap;
import java.util.Map;

/** Хранилище в памяти для тестов. */
public final class MemoryStore implements KeyValueStore {
    private final Map<String, Object> map = new HashMap<>();

    @Override
    public String getString(String key, String def) {
        Object v = map.get(key);
        return v instanceof String ? (String) v : def;
    }

    @Override
    public boolean getBoolean(String key, boolean def) {
        Object v = map.get(key);
        return v instanceof Boolean ? (Boolean) v : def;
    }

    @Override
    public long getLong(String key, long def) {
        Object v = map.get(key);
        return v instanceof Long ? (Long) v : def;
    }

    @Override
    public int getInt(String key, int def) {
        Object v = map.get(key);
        return v instanceof Integer ? (Integer) v : def;
    }

    @Override
    public Editor edit() {
        final Map<String, Object> pending = new HashMap<>();
        final java.util.Set<String> removals = new java.util.HashSet<>();
        return new Editor() {
            @Override
            public Editor putString(String key, String value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putBoolean(String key, boolean value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putLong(String key, long value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor putInt(String key, int value) {
                pending.put(key, value);
                return this;
            }

            @Override
            public Editor remove(String key) {
                removals.add(key);
                return this;
            }

            @Override
            public void commit() {
                map.keySet().removeAll(removals);
                map.putAll(pending);
            }
        };
    }
}
