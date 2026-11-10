package app.ringshift.core;

import org.json.JSONException;
import org.json.JSONObject;

/** Импортированная мелодия. {@code uri} — адрес записи в MediaStore (копия файла в Ringtones/RingShift). */
public final class Track {
    public final String id;
    public final String uri;
    public final String displayName;
    public final String title;
    public final String mimeType;
    public final long sizeBytes;
    public final long durationMs;
    public final long addedAt;

    public Track(String id, String uri, String displayName, String title, String mimeType,
                 long sizeBytes, long durationMs, long addedAt) {
        this.id = id;
        this.uri = uri;
        this.displayName = displayName;
        this.title = title;
        this.mimeType = mimeType;
        this.sizeBytes = sizeBytes;
        this.durationMs = durationMs;
        this.addedAt = addedAt;
    }

    public JSONObject toJson() throws JSONException {
        JSONObject o = new JSONObject();
        o.put("id", id);
        o.put("uri", uri);
        o.put("name", displayName);
        o.put("title", title);
        o.put("mime", mimeType);
        o.put("size", sizeBytes);
        o.put("dur", durationMs);
        o.put("added", addedAt);
        return o;
    }

    public static Track fromJson(JSONObject o) throws JSONException {
        return new Track(
                o.getString("id"),
                o.getString("uri"),
                o.optString("name", ""),
                o.optString("title", o.optString("name", "")),
                o.optString("mime", ""),
                o.optLong("size", 0),
                o.optLong("dur", 0),
                o.optLong("added", 0));
    }
}
