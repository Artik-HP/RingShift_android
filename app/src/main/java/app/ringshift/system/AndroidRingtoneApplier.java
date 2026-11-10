package app.ringshift.system;

import android.content.ContentResolver;
import android.content.Context;
import android.database.Cursor;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.BaseColumns;
import android.provider.Settings;

import app.ringshift.core.RingtoneApplier;

/** Установка системного рингтона через RingtoneManager (нужно WRITE_SETTINGS, root не нужен). */
public final class AndroidRingtoneApplier implements RingtoneApplier {
    /** Samsung One UI хранит рингтон второй SIM в отдельном ключе Settings.System. Не часть публичного API Android. */
    static final String SAMSUNG_SIM2_KEY = "ringtone_2";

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
        Uri u = RingtoneManager.getActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE);
        return u == null ? null : u.toString();
    }

    @Override
    public void setDefault(String uri) throws ApplyException {
        try {
            RingtoneManager.setActualDefaultRingtoneUri(context, RingtoneManager.TYPE_RINGTONE,
                    uri == null ? null : Uri.parse(uri));
        } catch (SecurityException e) {
            throw new ApplyException("нет разрешения на изменение системных настроек", true, e);
        } catch (RuntimeException e) {
            throw new ApplyException(String.valueOf(e.getMessage()), false, e);
        }
        if (uri != null && getDefault() == null) {
            throw new ApplyException("система не приняла эту мелодию (проверьте формат файла)", false, null);
        }
    }

    @Override
    public String getSim2() {
        try {
            return Settings.System.getString(context.getContentResolver(), SAMSUNG_SIM2_KEY);
        } catch (RuntimeException e) {
            return null;
        }
    }

    @Override
    public void setSim2(String uri) throws ApplyException {
        try {
            Settings.System.putString(context.getContentResolver(), SAMSUNG_SIM2_KEY, uri);
        } catch (SecurityException e) {
            throw new ApplyException("нет разрешения на изменение системных настроек", true, e);
        } catch (RuntimeException e) {
            throw new ApplyException(String.valueOf(e.getMessage()), false, e);
        }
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
