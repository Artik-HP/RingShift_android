package app.ringshift.core;

import app.ringshift.data.StateRepository;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Random;
import java.util.concurrent.TimeUnit;

/**
 * Вся бизнес-логика ротации. Не зависит от Android: тестируется на JVM с поддельным {@link RingtoneApplier}.
 * Все публичные методы выполняются под одним замком, поэтому UI и BroadcastReceiver не гоняются друг с другом.
 */
public final class RingShiftController {
    private static final Object LOCK = new Object();

    public static final String MSG_NO_TRACKS = "Сначала добавьте хотя бы одну мелодию.";
    public static final String MSG_NO_WRITE = "Нужно разрешение «Изменение системных настроек» — без него Android не даёт менять рингтон.";
    static final String MSG_SIM2_PREFIX = "SIM 2 / eSIM: ";
    public static final String MSG_NOT_ENABLED = "Ротация выключена.";

    private final StateRepository repo;
    private final RingtoneApplier applier;
    private final Random rnd;
    private final Clock clock;

    public interface Clock {
        long now();
    }

    public RingShiftController(StateRepository repo, RingtoneApplier applier, Random rnd, Clock clock) {
        this.repo = repo;
        this.applier = applier;
        this.rnd = rnd;
        this.clock = clock;
    }

    // ---------------------------------------------------------------- включение / выключение

    public OpResult enable() {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (s.tracks.isEmpty()) {
                return OpResult.fail(MSG_NO_TRACKS);
            }
            if (!applier.canWriteSettings()) {
                return OpResult.needPermission(MSG_NO_WRITE);
            }
            s.lastError = null;
            boolean savedHere = false;
            if (!s.originalSaved) {
                s.originalUri = applier.getDefault();
                s.originalSaved = true;
                savedHere = true;
            }
            s.bag.clear();
            s.currentId = null;
            s.enabled = true;
            String first = s.mode == Mode.SEQUENTIAL
                    ? s.tracks.get(0).id
                    : RotationEngine.pickNext(s.ids(), null, s.mode, s.bag, rnd);
            OpResult r = applyTrack(s, first);
            if (!r.ok) {
                s.enabled = false;
                if (savedHere) {
                    s.originalSaved = false;
                    s.originalUri = null;
                }
                repo.save(s);
                return r;
            }
            s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
            repo.save(s);
            return OpResult.ok("Ротация включена.");
        }
    }

    /** Выключить и вернуть первоначальный рингтон. Если вернуть не удалось — остаётся включённой и сообщает причину. */
    public OpResult disable() {
        synchronized (LOCK) {
            AppState s = repo.load();
            OpResult r = disableInternal(s);
            repo.save(s);
            return r;
        }
    }

    private OpResult disableInternal(AppState s) {
        if (s.original2Saved) {
            OpResult restored = restoreSim2(s);
            if (!restored.ok) {
                setError(s, restored.message);
                return restored;
            }
        }
        if (s.originalSaved) {
            if (!applier.canWriteSettings()) {
                setError(s, MSG_NO_WRITE);
                return OpResult.needPermission("Не удалось вернуть прежний рингтон: " + MSG_NO_WRITE);
            }
            try {
                applier.setDefault(s.originalUri);
            } catch (RingtoneApplier.ApplyException e) {
                String m = "Не удалось вернуть прежний рингтон: " + e.getMessage();
                setError(s, m);
                return e.permission ? OpResult.needPermission(m) : OpResult.fail(m);
            }
            s.originalSaved = false;
            s.originalUri = null;
        }
        s.sim2CheckedAt = 0;
        s.sim2Error = null;
        s.enabled = false;
        s.pausedUntil = 0;
        s.currentId = null;
        s.nextId = null;
        s.bag.clear();
        return OpResult.ok("Ротация выключена, прежний рингтон возвращён.");
    }

    // ---------------------------------------------------------------- смена мелодии

    /** Принудительно перейти к следующей мелодии (кнопка «Переключить» и конец звонка). */
    public OpResult advance() {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (!s.enabled) {
                return OpResult.fail(MSG_NOT_ENABLED);
            }
            if (s.tracks.isEmpty()) {
                OpResult restored = disableInternal(s);
                repo.save(s);
                return restored.ok ? OpResult.fail(MSG_NO_TRACKS) : restored;
            }
            s.lastError = null;
            String candidate = s.nextId;
            if (s.find(candidate) == null || (s.tracks.size() > 1 && candidate.equals(s.currentId))) {
                candidate = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
            }
            OpResult r = applyTrack(s, candidate);
            if (r.ok) {
                s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
            }
            repo.save(s);
            return r;
        }
    }

    /** Вызывается по окончании входящего звонка. */
    public OpResult onIncomingCallEnded(boolean answered) {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (!s.enabled) {
                return OpResult.fail(MSG_NOT_ENABLED);
            }
            if (!answered && !s.rotateOnUnanswered) {
                return OpResult.ok("Вызов без ответа — смена мелодии отключена в настройках.");
            }
            if (s.pausedUntil > clock.now()) {
                return OpResult.ok("Автоматическая смена мелодии на паузе.");
            }
            return advance();
        }
    }

    /** Сделать выбранную мелодию текущей прямо сейчас. */
    public OpResult setCurrent(String trackId) {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (!s.enabled) {
                return OpResult.fail("Сначала включите ротацию.");
            }
            if (s.find(trackId) == null) {
                return OpResult.fail("Мелодия не найдена.");
            }
            s.bag.remove(trackId);
            s.lastError = null;
            OpResult r = applyTrack(s, trackId);
            if (r.ok) {
                s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
            }
            repo.save(s);
            return r;
        }
    }

    /**
     * Ставит мелодию как рингтон. Недоступные файлы удаляются из списка, и берётся следующая.
     * При отсутствии разрешения состояние не меняется.
     */
    private OpResult applyTrack(AppState s, String startId) {
        String id = startId;
        String cursor = s.currentId; // «откуда» выбираем следующую при пропуске негодных файлов
        int attempts = s.tracks.size() + 1;
        String lastFailure = null;
        for (int i = 0; i < attempts && id != null; i++) {
            Track t = s.find(id);
            if (t == null) {
                id = RotationEngine.pickNext(s.ids(), cursor, s.mode, s.bag, rnd);
                continue;
            }
            if (!applier.canWriteSettings()) {
                setError(s, MSG_NO_WRITE);
                return OpResult.needPermission(MSG_NO_WRITE);
            }
            if (!applier.exists(t.uri)) {
                s.tracks.remove(t);
                s.bag.remove(t.id);
                lastFailure = "Файл «" + t.title + "» недоступен и убран из списка.";
                setError(s, lastFailure);
                id = RotationEngine.pickNext(s.ids(), cursor, s.mode, s.bag, rnd);
                continue;
            }
            try {
                applier.setDefault(t.uri);
            } catch (RingtoneApplier.ApplyException e) {
                if (e.permission) {
                    setError(s, MSG_NO_WRITE);
                    return OpResult.needPermission(MSG_NO_WRITE);
                }
                lastFailure = "Система отклонила «" + t.title + "»: " + e.getMessage();
                setError(s, lastFailure);
                // пробуем следующую мелодию; эту считаем «пройденной»
                cursor = t.id;
                id = RotationEngine.pickNext(s.ids(), cursor, s.mode, s.bag, rnd);
                if (id != null && id.equals(t.id)) {
                    break;
                }
                continue;
            }
            s.currentId = t.id;
            s.lastChangeAt = clock.now();
            s.rotations++;
            if (s.applyAllSims && applier.supportsSim2()) {
                if (!writeSim2(s, t.uri)) {
                    setError(s, MSG_SIM2_PREFIX + s.sim2Error);
                }
            }
            return OpResult.ok("Установлена мелодия «" + t.title + "».");
        }
        if (s.tracks.isEmpty()) {
            OpResult restored = disableInternal(s);
            return restored.ok
                    ? OpResult.fail("Все файлы мелодий недоступны. Ротация выключена, прежний рингтон возвращён.")
                    : restored;
        }
        return OpResult.fail(lastFailure != null ? lastFailure : "Не удалось установить ни одну мелодию.");
    }

    // ---------------------------------------------------------------- список мелодий

    /** Добавляет уже импортированные в MediaStore мелодии. */
    public OpResult addTracks(List<Track> added) {
        synchronized (LOCK) {
            AppState s = repo.load();
            int n = 0;
            for (Track t : added) {
                boolean dup = false;
                for (Track e : s.tracks) {
                    if (e.uri.equals(t.uri)) {
                        dup = true;
                        break;
                    }
                }
                if (!dup) {
                    s.tracks.add(t);
                    n++;
                }
            }
            if (s.enabled) {
                ensureNextValid(s);
            }
            repo.save(s);
            return OpResult.ok("Добавлено мелодий: " + n);
        }
    }

    /** Убирает мелодию из списка; сам файл удаляет вызывающий код. Возвращает удалённую запись через {@code out}. */
    public OpResult removeTrack(String trackId, List<Track> out) {
        synchronized (LOCK) {
            AppState s = repo.load();
            Track t = s.find(trackId);
            if (t == null) {
                return OpResult.fail("Мелодия не найдена.");
            }
            OpResult result = OpResult.ok("Мелодия удалена.");
            if (s.enabled && s.tracks.size() == 1) {
                OpResult restored = disableInternal(s);
                if (!restored.ok) {
                    repo.save(s);
                    return restored;
                }
                result = OpResult.ok("Последняя мелодия удалена — ротация выключена, прежний рингтон возвращён.");
            }
            String successor = s.nextId;
            boolean wasCurrent = trackId.equals(s.currentId);
            s.tracks.remove(t);
            s.bag.remove(trackId);
            if (out != null) {
                out.add(t);
            }
            if (s.enabled) {
                if (wasCurrent) {
                    String candidate = s.find(successor) != null ? successor
                            : RotationEngine.pickNext(s.ids(), null, s.mode, s.bag, rnd);
                    OpResult r = applyTrack(s, candidate);
                    if (r.ok) {
                        s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
                    } else {
                        result = r;
                    }
                } else {
                    ensureNextValid(s);
                }
            }
            repo.save(s);
            return result;
        }
    }

    private void ensureNextValid(AppState s) {
        boolean invalid = s.find(s.nextId) == null
                || (s.tracks.size() > 1 && s.nextId.equals(s.currentId));
        if (invalid) {
            s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
        }
    }

    // ---------------------------------------------------------------- настройки

    /** Обновляет второй слот после перехода с прямой записи ringtone_2 на системный setter. */
    public void syncSecondSlotAfterUpgrade() {
        synchronized (LOCK) {
            AppState s = repo.load();
            Track current = s.find(s.currentId);
            if (s.enabled && s.applyAllSims && !s.sim2UsesSystemSetter && current != null
                    && applier.supportsSim2() && applier.canWriteSettings() && applier.exists(current.uri)) {
                boolean applied = writeSim2(s, current.uri);
                if (applied && s.lastError != null && s.lastError.startsWith(MSG_SIM2_PREFIX)) {
                    s.lastError = null;
                }
                repo.save(s);
            }
        }
    }

    public OpResult togglePause() {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (!s.enabled) {
                return OpResult.fail(MSG_NOT_ENABLED);
            }
            long now = clock.now();
            s.pausedUntil = s.pausedUntil > now ? 0 : now + TimeUnit.HOURS.toMillis(1);
            repo.save(s);
            return OpResult.ok("");
        }
    }

    public void setMode(Mode mode) {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (s.mode == mode) {
                return;
            }
            s.mode = mode;
            s.bag.clear();
            if (s.enabled) {
                s.nextId = RotationEngine.pickNext(s.ids(), s.currentId, s.mode, s.bag, rnd);
            }
            repo.save(s);
        }
    }

    public void setRotateOnUnanswered(boolean value) {
        synchronized (LOCK) {
            AppState s = repo.load();
            s.rotateOnUnanswered = value;
            repo.save(s);
        }
    }

    public OpResult setApplyAllSims(boolean value) {
        synchronized (LOCK) {
            AppState s = repo.load();
            if (s.applyAllSims == value) {
                return OpResult.ok("");
            }
            s.applyAllSims = value;
            OpResult result = OpResult.ok("");
            if (s.enabled) {
                if (value) {
                    Track cur = s.find(s.currentId);
                    if (cur != null && !writeSim2(s, cur.uri)) {
                        // опцию оставляем включённой: статус слота 2 виден на экране, следующая смена попробует снова
                        result = OpResult.fail(MSG_SIM2_PREFIX + s.sim2Error);
                    }
                } else {
                    result = restoreSim2(s);
                    if (!result.ok) {
                        s.applyAllSims = true;
                        repo.save(s);
                        return result;
                    }
                    s.sim2CheckedAt = 0;
                    s.sim2Error = null;
                }
            }
            repo.save(s);
            return result;
        }
    }

    public void clearError() {
        synchronized (LOCK) {
            AppState s = repo.load();
            s.lastError = null;
            repo.save(s);
        }
    }

    public AppState snapshot() {
        synchronized (LOCK) {
            return repo.load();
        }
    }

    // ---------------------------------------------------------------- вспомогательное

    /** Пишет мелодию в слот 2 (SIM 2 / eSIM) и запоминает результат. Сбой не трогает основной рингтон. */
    private boolean writeSim2(AppState s, String uri) {
        s.sim2CheckedAt = clock.now();
        try {
            if (!s.original2Saved) {
                s.original2Uri = applier.getSim2();
                s.original2Saved = true;
            }
            applier.setSim2(uri);
            s.sim2Error = null;
            s.sim2UsesSystemSetter = true;
            return true;
        } catch (RingtoneApplier.ApplyException e) {
            s.sim2Error = e.getMessage();
            return false;
        }
    }

    private OpResult restoreSim2(AppState s) {
        if (!s.original2Saved) {
            return OpResult.ok("");
        }
        try {
            if (applier.supportsSim2() && !Objects.equals(s.original2Uri, applier.getSim2())) {
                applier.setSim2(s.original2Uri);
            }
        } catch (RingtoneApplier.ApplyException e) {
            String message = MSG_SIM2_PREFIX + "не удалось вернуть прежнюю мелодию (" + e.getMessage() + ")";
            return e.permission ? OpResult.needPermission(message) : OpResult.fail(message);
        }
        s.original2Saved = false;
        s.original2Uri = null;
        return OpResult.ok("");
    }

    private void setError(AppState s, String message) {
        s.lastError = message;
        s.lastErrorAt = clock.now();
    }

    /** Для тестов и UI: копия списка идентификаторов. */
    public List<String> trackIds() {
        return new ArrayList<>(snapshot().ids());
    }
}
