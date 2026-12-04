package app.ringshift.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Looper;
import android.provider.Settings;
import android.telephony.SubscriptionManager;
import android.telephony.TelephonyManager;

import androidx.test.core.app.ApplicationProvider;

import app.ringshift.core.AppState;
import app.ringshift.core.OpResult;
import app.ringshift.core.RingShiftController;
import app.ringshift.core.Track;
import app.ringshift.system.Deps;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import org.robolectric.shadows.ShadowContentResolver;
import org.robolectric.util.ReflectionHelpers;

import java.util.ArrayList;
import java.util.List;

/** Проверяет настоящую цепочку: broadcast PHONE_STATE → манифестный ресивер → трекер → контроллер → рингтон. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PhoneStateReceiverTest {
    @Implements(RingtoneManager.class)
    public static final class SamsungRingtones {
        @Implementation
        protected static void setActualDefaultRingtoneUri(Context context, int type, Uri uri) {
            Settings.System.putString(context.getContentResolver(), setting(type),
                    uri == null ? null : uri.toString());
        }

        @Implementation
        protected static Uri getActualDefaultRingtoneUri(Context context, int type) {
            String uri = Settings.System.getString(context.getContentResolver(), setting(type));
            return uri == null ? null : Uri.parse(uri);
        }

        private static String setting(int type) {
            if (type == RingtoneManager.TYPE_RINGTONE) {
                return Settings.System.RINGTONE;
            }
            if (type == 128) {
                return "ringtone_2";
            }
            throw new IllegalArgumentException("Unexpected ringtone type: " + type);
        }
    }

    /** Заглушка MediaStore: любой запрос находит одну строку. */
    public static final class FakeMedia extends ContentProvider {
        @Override public boolean onCreate() { return true; }
        @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
            MatrixCursor c = new MatrixCursor(new String[]{"_id"});
            c.addRow(new Object[]{1L});
            return c;
        }
        @Override public String getType(Uri u) { return "audio/mpeg"; }
        @Override public Uri insert(Uri u, ContentValues v) { return null; }
        @Override public int delete(Uri u, String s, String[] a) { return 0; }
        @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
    }

    private Context ctx;
    private RingShiftController controller;

    @Before
    public void setUp() {
        ctx = ApplicationProvider.getApplicationContext();
        ctx.getSharedPreferences("ringshift_state", Context.MODE_PRIVATE).edit().clear().commit();
        ShadowContentResolver.registerProviderInternal("media", new FakeMedia());
        controller = Deps.controller(ctx);
        List<Track> tracks = new ArrayList<>();
        for (String n : new String[]{"a", "b", "c"}) {
            tracks.add(new Track(n, "content://media/external/audio/media/" + n, n + ".mp3", n, "audio/mpeg", 10, 1000, 1));
        }
        controller.addTracks(tracks);
    }

    private void send(String state) {
        Intent i = new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        i.putExtra(TelephonyManager.EXTRA_STATE, state);
        ctx.sendBroadcast(i);
        shadowOf(Looper.getMainLooper()).idle();
    }

    private void awaitRotations(int expected) throws InterruptedException {
        long end = System.currentTimeMillis() + 5000;
        while (System.currentTimeMillis() < end && controller.snapshot().rotations != expected) {
            Thread.sleep(25);
        }
        assertEquals(expected, controller.snapshot().rotations);
    }

    @Test
    public void realSettingsApiIsUsedAndWritePermissionIsDetected() {
        assertTrue("WRITE_SETTINGS объявлен в манифесте", Settings.System.canWrite(ctx));
        OpResult r = controller.enable();
        assertTrue(r.message, r.ok);
        AppState s = controller.snapshot();
        assertEquals("a", s.currentId);
        String actual = android.media.RingtoneManager
                .getActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_RINGTONE).toString();
        assertTrue(actual, actual.contains("media/external/audio/media/a"));
    }

    @Test
    public void answeredCallThroughManifestReceiverRotatesOnce() throws Exception {
        OpResult enabled = controller.enable();
        assertTrue(enabled.message, enabled.ok);
        assertEquals(1, controller.snapshot().rotations);
        send("RINGING");
        send("RINGING"); // дубль от Samsung
        send("OFFHOOK");
        send("IDLE");
        send("IDLE");    // дубль
        awaitRotations(2);
        assertEquals("b", controller.snapshot().currentId);
    }

    @Test
    @Config(shadows = SamsungRingtones.class)
    public void callOnSim2OrEsimChangesRingtoneInBothSlots() throws Exception {
        ReflectionHelpers.setStaticField(Build.class, "MANUFACTURER", "samsung");
        OpResult enabled = controller.enable();
        assertTrue(enabled.message, enabled.ok);
        assertTrue(slot1().contains("media/a"));
        assertTrue(slot2().contains("media/a"));
        // звонок на линию в слоте 2 (физическая SIM 2 или eSIM): так его помечает Samsung
        for (String st : new String[]{"RINGING", "OFFHOOK", "IDLE"}) {
            Intent i = new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
            i.putExtra(TelephonyManager.EXTRA_STATE, st);
            if ("RINGING".equals(st)) {
                i.putExtra("slot", 1);
            } else {
                i.putExtra(SubscriptionManager.EXTRA_SLOT_INDEX, 1);
            }
            ctx.sendBroadcast(i);
            shadowOf(Looper.getMainLooper()).idle();
        }
        awaitRotations(2);
        assertTrue(slot1(), slot1().contains("media/b"));
        assertTrue(slot2(), slot2().contains("media/b"));
        AppState s = controller.snapshot();
        assertTrue(s.sim2CheckedAt > 0);
        assertEquals(null, s.sim2Error);
        assertTrue(controller.disable().ok);
        assertEquals("исходная мелодия слота 2 (её не было) возвращена", null, Settings.System.getString(ctx.getContentResolver(), "ringtone_2"));
    }

    private String slot1() {
        Uri u = android.media.RingtoneManager.getActualDefaultRingtoneUri(ctx, android.media.RingtoneManager.TYPE_RINGTONE);
        return String.valueOf(u);
    }

    private String slot2() {
        return String.valueOf(Settings.System.getString(ctx.getContentResolver(), "ringtone_2"));
    }

    @Test
    public void missedCallRotatesAndOutgoingCallDoesNot() throws Exception {
        assertTrue(controller.enable().ok);
        send("OFFHOOK"); // исходящий
        send("IDLE");
        Thread.sleep(300);
        assertEquals(1, controller.snapshot().rotations);
        send("RINGING"); // пропущенный
        send("IDLE");
        awaitRotations(2);
    }

    @Test
    public void disabledRotationIgnoresCalls() throws Exception {
        send("RINGING");
        send("IDLE");
        Thread.sleep(300);
        assertEquals(0, controller.snapshot().rotations);
        assertEquals(false, controller.snapshot().enabled);
    }

    @Test
    public void garbageBroadcastDoesNotCrash() throws Exception {
        assertTrue(controller.enable().ok);
        ctx.sendBroadcast(new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED)); // без extras
        Intent bad = new Intent(TelephonyManager.ACTION_PHONE_STATE_CHANGED);
        bad.putExtra(TelephonyManager.EXTRA_STATE, "что-то странное");
        ctx.sendBroadcast(bad);
        shadowOf(Looper.getMainLooper()).idle();
        Thread.sleep(300);
        assertEquals(1, controller.snapshot().rotations);
    }
}
