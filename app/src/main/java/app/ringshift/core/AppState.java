package app.ringshift.core;

import java.util.ArrayList;
import java.util.List;

/** Полное сохраняемое состояние приложения. Хранится одним JSON-документом (запись атомарна). */
public final class AppState {
    public List<Track> tracks = new ArrayList<>();
    public boolean enabled;
    public Mode mode = Mode.SEQUENTIAL;
    /** Менять мелодию и после пропущенных/отклонённых вызовов. */
    public boolean rotateOnUnanswered = true;
    /**
     * Менять мелодию на всех SIM: кроме общего рингтона (слот 1) писать её и в слот 2 Samsung
     * (физическая SIM 2 или eSIM). По умолчанию включено.
     */
    public boolean applyAllSims = true;
    public long pausedUntil;

    public String currentId;
    public String nextId;
    /** Оставшиеся в текущем «круге» мелодии для случайного режима. */
    public List<String> bag = new ArrayList<>();

    public boolean originalSaved;
    public String originalUri;
    public boolean original2Saved;
    public String original2Uri;

    /** Результат последней записи мелодии в слот 2: 0 — ещё не писали; ошибка null — успешно. */
    public long sim2CheckedAt;
    public String sim2Error;
    public boolean sim2UsesSystemSetter;

    public long lastChangeAt;
    public int rotations;
    public String lastError;
    public long lastErrorAt;

    public Track find(String id) {
        if (id == null) {
            return null;
        }
        for (Track t : tracks) {
            if (t.id.equals(id)) {
                return t;
            }
        }
        return null;
    }

    public List<String> ids() {
        List<String> ids = new ArrayList<>(tracks.size());
        for (Track t : tracks) {
            ids.add(t.id);
        }
        return ids;
    }
}
