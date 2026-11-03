package app.ringshift.core;

import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Чистая логика выбора следующей мелодии (без Android).
 *
 * <ul>
 *   <li>SEQUENTIAL — по кругу в порядке списка.</li>
 *   <li>RANDOM — «мешок»: каждая мелодия звучит один раз за круг, порядок внутри круга случайный;
 *       на стыке кругов первая мелодия нового круга никогда не совпадает с текущей.</li>
 * </ul>
 * Если мелодия одна, повтор неизбежен.
 */
public final class RotationEngine {
    private RotationEngine() {
    }

    /**
     * @param ids       идентификаторы мелодий в порядке списка
     * @param currentId сейчас установленная мелодия (может быть null или уже удалённой)
     * @param bag       изменяемый «мешок» оставшихся мелодий (используется только в RANDOM)
     * @return идентификатор следующей мелодии или null, если список пуст
     */
    public static String pickNext(List<String> ids, String currentId, Mode mode, List<String> bag, Random rnd) {
        if (ids.isEmpty()) {
            return null;
        }
        if (ids.size() == 1) {
            return ids.get(0);
        }
        if (mode == Mode.SEQUENTIAL) {
            int idx = currentId == null ? -1 : ids.indexOf(currentId);
            return ids.get((idx + 1) % ids.size());
        }
        bag.retainAll(ids);
        while (bag.remove(currentId)) {
            // текущая мелодия не должна выпасть повторно
        }
        if (bag.isEmpty()) {
            bag.addAll(ids);
            Collections.shuffle(bag, rnd);
            if (bag.get(0).equals(currentId)) {
                Collections.swap(bag, 0, 1 + rnd.nextInt(bag.size() - 1));
            }
        }
        return bag.remove(0);
    }
}
