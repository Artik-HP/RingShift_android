package app.ringshift.core;

import app.ringshift.data.KeyValueStore;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Превращает поток системных событий PHONE_STATE в факт «входящий звонок завершён».
 *
 * <p>Особенности, которые учтены:
 * <ul>
 *   <li>система часто присылает одно и то же состояние несколько раз (Samsung — дважды, с номером и без;
 *       на двух SIM — отдельно по каждой подписке) — дубликаты игнорируются;</li>
 *   <li>итоговое состояние — агрегат по всем SIM: RINGING &gt; OFFHOOK &gt; IDLE, поэтому «IDLE» от одной SIM
 *       не обрывает звонок на другой;</li>
 *   <li>исходящий звонок (IDLE → OFFHOOK → IDLE без RINGING) ничего не меняет;</li>
 *   <li>несколько входящих подряд внутри одной «сессии» (ожидание вызова) дают одну смену мелодии
 *       в момент, когда все звонки завершены;</li>
 *   <li>процесс может быть убит между событиями — состояние хранится на диске; «зависшие» записи
 *       (после перезагрузки или по таймауту) сбрасываются.</li>
 * </ul>
 * Пропущенный и отклонённый вызовы по PHONE_STATE неразличимы (оба RINGING → IDLE) без чтения журнала
 * вызовов (READ_CALL_LOG), поэтому оба сообщаются как {@link Outcome#UNANSWERED}.
 */
public final class CallTracker {
    public enum Outcome {NONE, ANSWERED, UNANSWERED}

    public static final String IDLE = "IDLE";
    public static final String RINGING = "RINGING";
    public static final String OFFHOOK = "OFFHOOK";

    /** Звонок не звонит дольше двух минут — запись о RINGING устарела (потерянное событие). */
    static final long RINGING_TTL_MS = 2 * 60 * 1000L;
    /** Разговор дольше 4 часов — запись об OFFHOOK считаем потерянной. */
    static final long OFFHOOK_TTL_MS = 4 * 60 * 60 * 1000L;

    private static final String K_MAP = "ct_map";
    private static final String K_INCOMING = "ct_incoming";
    private static final String K_FROM_IDLE = "ct_from_idle";
    private static final String K_ANSWERED = "ct_answered";
    private static final String K_BOOT = "ct_boot";

    private final KeyValueStore store;

    public CallTracker(KeyValueStore store) {
        this.store = store;
    }

    /**
     * @param state    "IDLE" / "RINGING" / "OFFHOOK"
     * @param sourceKey идентификатор источника (SIM/слот), для событий без SIM — любая постоянная строка
     * @param now      текущее время, мс
     * @param bootId   идентификатор загрузки системы (счётчик перезагрузок)
     */
    public synchronized Outcome onState(String state, String sourceKey, long now, int bootId) {
        if (!IDLE.equals(state) && !RINGING.equals(state) && !OFFHOOK.equals(state)) {
            return Outcome.NONE;
        }
        Map<String, long[]> map = readMap(); // key -> {stateCode, timestamp}
        boolean incoming = store.getBoolean(K_INCOMING, false);
        boolean fromIdle = store.getBoolean(K_FROM_IDLE, true);
        boolean answered = store.getBoolean(K_ANSWERED, false);

        if (store.getInt(K_BOOT, bootId) != bootId) {
            map.clear();
            incoming = false;
            answered = false;
        }
        expire(map, now);

        String before = aggregate(map);
        long[] prev = map.get(sourceKey);
        if (prev != null && code(state) == prev[0]) {
            // дубликат события от того же источника
            writeAll(map, incoming, fromIdle, answered, bootId);
            return Outcome.NONE;
        }
        if (IDLE.equals(state)) {
            map.remove(sourceKey);
        } else {
            map.put(sourceKey, new long[]{code(state), now});
        }
        String after = aggregate(map);

        Outcome result = Outcome.NONE;
        if (!after.equals(before)) {
            if (RINGING.equals(after)) {
                if (!incoming) {
                    incoming = true;
                    fromIdle = IDLE.equals(before);
                    answered = false;
                }
            } else if (OFFHOOK.equals(after)) {
                if (incoming && RINGING.equals(before)) {
                    answered = true;
                }
            } else { // IDLE
                if (incoming) {
                    result = (answered || !fromIdle) ? Outcome.ANSWERED : Outcome.UNANSWERED;
                }
                incoming = false;
                answered = false;
                fromIdle = true;
            }
        }
        writeAll(map, incoming, fromIdle, answered, bootId);
        return result;
    }

    private static String aggregate(Map<String, long[]> map) {
        boolean offhook = false;
        for (long[] v : map.values()) {
            if (v[0] == 2) {
                return RINGING;
            }
            if (v[0] == 1) {
                offhook = true;
            }
        }
        return offhook ? OFFHOOK : IDLE;
    }

    private static int code(String state) {
        return RINGING.equals(state) ? 2 : OFFHOOK.equals(state) ? 1 : 0;
    }

    private static void expire(Map<String, long[]> map, long now) {
        java.util.Iterator<Map.Entry<String, long[]>> it = map.entrySet().iterator();
        while (it.hasNext()) {
            long[] v = it.next().getValue();
            long age = now - v[1];
            if (age < 0) {
                v[1] = now; // часы перевели назад — запись не теряем
            } else if ((v[0] == 2 && age > RINGING_TTL_MS) || (v[0] == 1 && age > OFFHOOK_TTL_MS)) {
                it.remove();
            }
        }
    }

    private Map<String, long[]> readMap() {
        Map<String, long[]> map = new LinkedHashMap<>();
        String raw = store.getString(K_MAP, "");
        if (raw == null || raw.isEmpty()) {
            return map;
        }
        for (String part : raw.split(";")) {
            String[] f = part.split("\\|");
            if (f.length != 3) {
                continue;
            }
            try {
                map.put(f[0], new long[]{Long.parseLong(f[1]), Long.parseLong(f[2])});
            } catch (NumberFormatException ignored) {
                // повреждённая запись — пропускаем
            }
        }
        return map;
    }

    private void writeAll(Map<String, long[]> map, boolean incoming, boolean fromIdle, boolean answered, int bootId) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, long[]> e : map.entrySet()) {
            if (sb.length() > 0) {
                sb.append(';');
            }
            sb.append(e.getKey().replace(';', '_').replace('|', '_'))
                    .append('|').append(e.getValue()[0]).append('|').append(e.getValue()[1]);
        }
        store.edit()
                .putString(K_MAP, sb.toString())
                .putBoolean(K_INCOMING, incoming)
                .putBoolean(K_FROM_IDLE, fromIdle)
                .putBoolean(K_ANSWERED, answered)
                .putInt(K_BOOT, bootId)
                .commit();
    }
}
