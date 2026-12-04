package app.ringshift.system;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import app.ringshift.core.CallTracker;
import app.ringshift.core.OpResult;
import app.ringshift.core.RingShiftController;

/**
 * Принимает системное событие PHONE_STATE (объявлено в манифесте, поэтому работает без foreground-сервиса
 * и после перезагрузки). Работа выполняется на одном фоновом потоке в порядке получения событий.
 */
public final class PhoneStateReceiver extends BroadcastReceiver {
    private static final ExecutorService SERIAL = Executors.newSingleThreadExecutor();

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !TelephonyManager.ACTION_PHONE_STATE_CHANGED.equals(intent.getAction())) {
            return;
        }
        final String state = intent.getStringExtra(TelephonyManager.EXTRA_STATE);
        if (state == null) {
            return;
        }
        final String source = sourceOf(intent);
        final Context app = context.getApplicationContext();
        final long now = System.currentTimeMillis();
        final PendingResult pending = goAsync();
        SERIAL.execute(() -> {
            try {
                handle(app, state, source, now);
            } catch (RuntimeException e) {
                // Приёмник не должен падать: ошибка уйдёт в журнал системы, приложение продолжит работать.
                android.util.Log.e("RingShift", "Ошибка обработки состояния звонка", e);
            } finally {
                pending.finish();
            }
        });
    }

    private static String sourceOf(Intent intent) {
        int slot = intent.getIntExtra(SubscriptionManager.EXTRA_SLOT_INDEX,
                intent.getIntExtra("slot", intent.getIntExtra("phone", -1)));
        if (slot >= 0) {
            return "slot:" + slot;
        }
        int subscription = intent.getIntExtra(SubscriptionManager.EXTRA_SUBSCRIPTION_INDEX,
                intent.getIntExtra("subscription", -1));
        return "subscription:" + subscription;
    }

    static void handle(Context app, String state, String source, long now) {
        CallTracker.Outcome outcome = Deps.callTracker(app).onState(state, source, now, Deps.bootId(app));
        if (outcome == CallTracker.Outcome.NONE) {
            return;
        }
        RingShiftController controller = Deps.controller(app);
        OpResult r = controller.onIncomingCallEnded(outcome == CallTracker.Outcome.ANSWERED);
        android.util.Log.i("RingShift", "Звонок завершён (" + outcome + "): " + r.message);
    }
}
