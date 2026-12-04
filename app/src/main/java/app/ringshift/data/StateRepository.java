package app.ringshift.data;

import app.ringshift.core.AppState;
import app.ringshift.core.Mode;
import app.ringshift.core.Track;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Загрузка и сохранение {@link AppState}. Повреждённый JSON не роняет приложение — состояние сбрасывается. */
public final class StateRepository {
    private static final String KEY = "state_v1";
    private final KeyValueStore store;

    public StateRepository(KeyValueStore store) {
        this.store = store;
    }

    public AppState load() {
        String raw = store.getString(KEY, null);
        AppState s = new AppState();
        if (raw == null || raw.isEmpty()) {
            return s;
        }
        try {
            JSONObject o = new JSONObject(raw);
            JSONArray arr = o.optJSONArray("tracks");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    try {
                        s.tracks.add(Track.fromJson(arr.getJSONObject(i)));
                    } catch (JSONException skipBroken) {
                        // пропускаем одну повреждённую запись, остальные сохраняем
                    }
                }
            }
            s.enabled = o.optBoolean("enabled", false);
            s.mode = Mode.fromName(o.optString("mode", null));
            s.rotateOnUnanswered = o.optBoolean("unanswered", true);
            // ключ "sim2" из 1.0.0 (по умолчанию false) намеренно не читаем: в 1.1.0 все SIM включены по умолчанию
            s.applyAllSims = o.optBoolean("allSims", true);
            s.pausedUntil = o.optLong("pausedUntil", 0);
            s.currentId = optNullable(o, "current");
            s.nextId = optNullable(o, "next");
            JSONArray bag = o.optJSONArray("bag");
            if (bag != null) {
                for (int i = 0; i < bag.length(); i++) {
                    s.bag.add(bag.getString(i));
                }
            }
            s.originalSaved = o.optBoolean("origSaved", false);
            s.originalUri = optNullable(o, "origUri");
            s.original2Saved = o.optBoolean("orig2Saved", false);
            s.original2Uri = optNullable(o, "orig2Uri");
            s.sim2CheckedAt = o.optLong("sim2At", 0);
            s.sim2Error = optNullable(o, "sim2Err");
            s.sim2UsesSystemSetter = o.optBoolean("sim2UsesSystemSetter", false);
            s.lastChangeAt = o.optLong("lastChange", 0);
            s.rotations = o.optInt("rotations", 0);
            s.lastError = optNullable(o, "err");
            s.lastErrorAt = o.optLong("errAt", 0);
            return s;
        } catch (JSONException e) {
            return new AppState();
        }
    }

    public void save(AppState s) {
        try {
            JSONObject o = new JSONObject();
            JSONArray arr = new JSONArray();
            for (Track t : s.tracks) {
                arr.put(t.toJson());
            }
            o.put("tracks", arr);
            o.put("enabled", s.enabled);
            o.put("mode", s.mode.name());
            o.put("unanswered", s.rotateOnUnanswered);
            o.put("allSims", s.applyAllSims);
            o.put("pausedUntil", s.pausedUntil);
            o.put("current", s.currentId == null ? JSONObject.NULL : s.currentId);
            o.put("next", s.nextId == null ? JSONObject.NULL : s.nextId);
            o.put("bag", new JSONArray(s.bag));
            o.put("origSaved", s.originalSaved);
            o.put("origUri", s.originalUri == null ? JSONObject.NULL : s.originalUri);
            o.put("orig2Saved", s.original2Saved);
            o.put("orig2Uri", s.original2Uri == null ? JSONObject.NULL : s.original2Uri);
            o.put("sim2At", s.sim2CheckedAt);
            o.put("sim2Err", s.sim2Error == null ? JSONObject.NULL : s.sim2Error);
            o.put("sim2UsesSystemSetter", s.sim2UsesSystemSetter);
            o.put("lastChange", s.lastChangeAt);
            o.put("rotations", s.rotations);
            o.put("err", s.lastError == null ? JSONObject.NULL : s.lastError);
            o.put("errAt", s.lastErrorAt);
            store.edit().putString(KEY, o.toString()).commit();
        } catch (JSONException e) {
            throw new IllegalStateException("Не удалось сериализовать состояние", e);
        }
    }

    private static String optNullable(JSONObject o, String key) {
        if (!o.has(key) || o.isNull(key)) {
            return null;
        }
        return o.optString(key, null);
    }
}
