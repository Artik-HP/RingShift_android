package app.ringshift.system;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.provider.BaseColumns;
import android.provider.Settings;

import java.util.Objects;

import app.ringshift.core.RingtoneApplier;

/** Установка системного рингтона через RingtoneManager (нужно WRITE_SETTINGS, root не нужен). */
public final class AndroidRingtoneApplier implements RingtoneApplier {
    /**
     * Тип второго слота в Samsung One UI. Системный setter обновляет URI и метаданные рингтона
     * вместе. Прямая запись в ringtone_2 оставляет прежний путь к звуковому файлу.
     */
    static final int SAMSUNG_SLOT_2 = 128;

    private final Context context;

    public AndroidRingtoneApplier(Context context) {
        this.context = context.getApplicationContext();
    }

    @Override
    public boolean canWriteSettings() {
        return Settings.System.canWrite(context);
    }

    @Override
    public String getDefault() {
        return read(RingtoneManager.TYPE_RINGTONE);
    }

    @Override
    public void setDefault(String uri) throws ApplyException {
        write(RingtoneManager.TYPE_RINGTONE, uri);
    }

    @Override
    public String getSim2() throws ApplyException {
        checkSamsungSlot();
        try {
            return read(SAMSUNG_SLOT_2);
        } catch (RuntimeException e) {
            throw new ApplyException("не удалось прочитать мелодию для второго слота", false, e);
        }
    }

    @Override
    public void setSim2(String uri) throws ApplyException {
        checkSamsungSlot();
        write(SAMSUNG_SLOT_2, uri);
    }

    public static boolean isSamsung() {
        return "samsung".equalsIgnoreCase(Build.MANUFACTURER);
    }

    @Override
    public boolean supportsSim2() {
        return isSamsung();
    }

    private void checkSamsungSlot() throws ApplyException {
        if (!supportsSim2()) {
            throw new ApplyException("прошивка не поддерживает отдельную мелодию второго слота", false, null);
        }
    }

    private String read(int type) {
        Uri uri = RingtoneManager.getActualDefaultRingtoneUri(context, type);
        return uri == null ? null : uri.toString();
    }

    private void write(int type, String value) throws ApplyException {
        if (!canWriteSettings()) {
            throw new ApplyException("нет разрешения на изменение системных настроек", true, null);
        }
        try {
            RingtoneManager.setActualDefaultRingtoneUri(context, type, value == null ? null : Uri.parse(value));
            if (!matches(value, read(type))) {
                throw new ApplyException("телефон не сохранил выбранную мелодию", false, null);
            }
        } catch (SecurityException e) {
            throw new ApplyException("система запретила менять мелодию", !canWriteSettings(), e);
        } catch (RuntimeException e) {
            throw new ApplyException(String.valueOf(e.getMessage()), false, e);
        }
    }

    static boolean matches(String expected, String stored) {
        if (expected == null || stored == null) {
            return expected == stored;
        }
        Uri requested = Uri.parse(expected);
        Uri actual = Uri.parse(stored);
        // One UI may prepend the user ID and append the cached title to a MediaStore URI.
        if ("media".equals(requested.getHost()) && "media".equals(actual.getHost())) {
            return Objects.equals(requested.getScheme(), actual.getScheme())
                    && Objects.equals(requested.getPath(), actual.getPath())
                    && (requested.getUserInfo() == null || actual.getUserInfo() == null
                    || requested.getUserInfo().equals(actual.getUserInfo()));
        }
        return requested.equals(actual);
    }

    @Override
    public boolean exists(String uri) {
        ContentResolver cr = context.getContentResolver();
        try (Cursor c = cr.query(Uri.parse(uri), new String[]{BaseColumns._ID}, null, null, null)) {
            return c != null && c.moveToFirst();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
