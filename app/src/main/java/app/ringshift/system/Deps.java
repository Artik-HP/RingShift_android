package app.ringshift.system;

import android.content.Context;
import android.provider.Settings;

import java.util.Random;

import app.ringshift.core.CallTracker;
import app.ringshift.core.RingShiftController;
import app.ringshift.data.SharedPrefsStore;
import app.ringshift.data.StateRepository;

/** Сборка объектов приложения (без DI-фреймворка — приложение маленькое). */
public final class Deps {
    private Deps() {
    }

    public static RingShiftController controller(Context context) {
        return new RingShiftController(
                new StateRepository(new SharedPrefsStore(context)),
                new AndroidRingtoneApplier(context),
                new Random(),
                System::currentTimeMillis);
    }

    public static CallTracker callTracker(Context context) {
        return new CallTracker(new SharedPrefsStore(context));
    }

    /** Счётчик загрузок системы: меняется после перезагрузки, позволяет сбросить «зависшие» состояния звонка. */
    public static int bootId(Context context) {
        try {
            return Settings.Global.getInt(context.getContentResolver(), Settings.Global.BOOT_COUNT, 0);
        } catch (RuntimeException e) {
            return 0;
        }
    }
}
