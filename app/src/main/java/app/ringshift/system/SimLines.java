package app.ringshift.system;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Активные линии связи (физические SIM и eSIM) — только для показа на экране. */
public final class SimLines {
    public static final class Line {
        /** Слот с нуля: 0 — слот 1 (общий рингтон), 1 — слот 2 (ключ Samsung ringtone_2). */
        public final int slot;
        public final String name;
        public final boolean esim;

        public Line(int slot, String name, boolean esim) {
            this.slot = slot;
            this.name = name;
            this.esim = esim;
        }
    }

    private SimLines() {
    }

    /** Пустой список, если нет разрешения «Телефон», нет телефонии или система не ответила. */
    public static List<Line> active(Context context) {
        List<Line> out = new ArrayList<>();
        if (context.checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            return out;
        }
        SubscriptionManager sm = context.getSystemService(SubscriptionManager.class);
        if (sm == null) {
            return out;
        }
        List<SubscriptionInfo> list;
        try {
            list = sm.getActiveSubscriptionInfoList();
        } catch (RuntimeException e) {
            return out;
        }
        if (list == null) {
            return out;
        }
        for (SubscriptionInfo info : list) {
            if (info.getSimSlotIndex() < 0) {
                continue;
            }
            CharSequence n = info.getDisplayName();
            out.add(new Line(info.getSimSlotIndex(), n == null ? "" : n.toString().trim(), info.isEmbedded()));
        }
        Collections.sort(out, (a, b) -> Integer.compare(a.slot, b.slot));
        return out;
    }
}
