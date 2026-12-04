package app.ringshift.android;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.telephony.SubscriptionManager;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import app.ringshift.R;
import app.ringshift.core.AppState;
import app.ringshift.core.Mode;
import app.ringshift.core.Track;
import app.ringshift.data.SharedPrefsStore;
import app.ringshift.data.StateRepository;
import app.ringshift.ui.MainActivity;

import com.google.android.material.materialswitch.MaterialSwitch;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSubscriptionManager.SubscriptionInfoBuilder;
import org.robolectric.util.ReflectionHelpers;

import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class MainActivityTest {
    private Context ctx;

    @Before
    public void setUp() {
        ReflectionHelpers.setStaticField(Build.class, "MANUFACTURER", "samsung");
        ctx = ApplicationProvider.getApplicationContext();
        ctx.getSharedPreferences("ringshift_state", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private static Track track(String id, String title) {
        return new Track(id, "content://media/external/audio/media/" + id, title + ".mp3", title,
                "audio/mpeg", 2_000_000, 65_000, 1);
    }

    @Test
    public void emptyStateShowsHintAndDisabledRotation() {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                assertEquals(View.VISIBLE, a.findViewById(R.id.emptyText).getVisibility());
                assertFalse(((MaterialSwitch) a.findViewById(R.id.switchEnabled)).isChecked());
                assertEquals("Мелодии (0)", ((TextView) a.findViewById(R.id.tracksTitle)).getText().toString());
                assertFalse(a.findViewById(R.id.btnNext).isEnabled());
                assertEquals(View.GONE, a.findViewById(R.id.errorCard).getVisibility());
            });
        }
    }

    @Test
    public void savedStateIsShownAfterRestart() {
        AppState s = new AppState();
        s.tracks.add(track("1", "Первая"));
        s.tracks.add(track("2", "Вторая"));
        s.enabled = true;
        s.mode = Mode.RANDOM;
        s.currentId = "1";
        s.nextId = "2";
        s.rotations = 3;
        s.lastChangeAt = 1_700_000_000_000L;
        s.lastError = "Тестовая ошибка";
        new StateRepository(new SharedPrefsStore(ctx)).save(s);

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                RecyclerView list = a.findViewById(R.id.trackList);
                list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                list.layout(0, 0, 1080, list.getMeasuredHeight());
                assertEquals(2, list.getAdapter().getItemCount());
                assertEquals(View.GONE, a.findViewById(R.id.emptyText).getVisibility());
                assertTrue(((MaterialSwitch) a.findViewById(R.id.switchEnabled)).isChecked());
                assertTrue(a.findViewById(R.id.btnNext).isEnabled());
                assertEquals("Сейчас играет: Первая", ((TextView) a.findViewById(R.id.currentText)).getText().toString());
                assertEquals("Следующая: Вторая", ((TextView) a.findViewById(R.id.nextText)).getText().toString());
                assertTrue(((TextView) a.findViewById(R.id.statusText)).getText().toString().contains("случайно"));
                assertEquals(View.VISIBLE, a.findViewById(R.id.errorCard).getVisibility());
                assertEquals("Тестовая ошибка", ((TextView) a.findViewById(R.id.errorText)).getText().toString());
                assertNotNull(list.findViewHolderForAdapterPosition(0));
                TextView meta = list.findViewHolderForAdapterPosition(0).itemView.findViewById(R.id.trackMeta);
                assertEquals("MP3 · 1:05 · 1.9 МБ", meta.getText().toString());
            });
        }
    }

    @Test
    public void enablingWithoutTracksExplainsWhatToDo() throws Exception {
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> a.<MaterialSwitch>findViewById(R.id.switchEnabled).performClick());
            android.app.AlertDialog dialog = null;
            long end = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < end) {
                shadowOf(Looper.getMainLooper()).idle();
                androidx.appcompat.app.AlertDialog d =
                        (androidx.appcompat.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
                if (d != null && d.isShowing()) {
                    TextView msg = d.findViewById(android.R.id.message);
                    assertEquals("Сначала добавьте хотя бы одну мелодию.", msg.getText().toString());
                    sc.onActivity(a -> assertFalse(a.<MaterialSwitch>findViewById(R.id.switchEnabled).isChecked()));
                    return;
                }
                Thread.sleep(50);
            }
            throw new AssertionError("Диалог с подсказкой не появился");
        }
    }

    @Test
    public void developerCreditIsPinnedToBottomEvenWithLongList() {
        AppState s = new AppState();
        for (int i = 0; i < 40; i++) s.tracks.add(track(String.valueOf(i), "Мелодия " + i));
        new StateRepository(new SharedPrefsStore(ctx)).save(s);

        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                View root = a.findViewById(R.id.root);
                int w = 1080, h = 2400;
                root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
                root.layout(0, 0, w, h);

                TextView credit = a.findViewById(R.id.developerCredit);
                assertEquals("разработчик Artik_HP", credit.getText().toString());
                assertEquals(View.VISIBLE, credit.getVisibility());
                assertTrue("Подпись должна быть мелкой", credit.getTextSize() < 14 * a.getResources().getDisplayMetrics().scaledDensity);
                assertTrue(credit.getHeight() > 0);
                assertEquals(h - root.getPaddingBottom(), credit.getBottom());

                View scroll = (View) a.findViewById(R.id.trackList).getParent().getParent();
                assertEquals(scroll.getBottom(), credit.getTop());
            });
        }
    }

    private void givenLines(boolean withSlot2) {
        shadowOf((Application) ctx).grantPermissions(Manifest.permission.READ_PHONE_STATE);
        SubscriptionManager sm = ctx.getSystemService(SubscriptionManager.class);
        java.util.List<android.telephony.SubscriptionInfo> list = new java.util.ArrayList<>();
        list.add(SubscriptionInfoBuilder.newBuilder().setId(1).setSimSlotIndex(0)
                .setDisplayName("МТС").setIsEmbedded(false).buildSubscriptionInfo());
        if (withSlot2) {
            list.add(SubscriptionInfoBuilder.newBuilder().setId(2).setSimSlotIndex(1)
                    .setDisplayName("Билайн").setIsEmbedded(true).buildSubscriptionInfo());
        }
        shadowOf(sm).setActiveSubscriptionInfoList(list);
    }

    private void givenEnabledState(String sim2Error) {
        AppState s = new AppState();
        s.tracks.add(track("1", "Первая"));
        s.enabled = true;
        s.currentId = "1";
        s.sim2CheckedAt = 1_700_000_000_000L;
        s.sim2Error = sim2Error;
        new StateRepository(new SharedPrefsStore(ctx)).save(s);
    }

    @Test
    public void simStatusShowsSim1AndEsimBothChanging() {
        givenLines(true);
        givenEnabledState(null);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                assertTrue(((android.widget.CheckBox) a.findViewById(R.id.checkAllSims)).isChecked());
                TextView t = a.findViewById(R.id.simStatusText);
                assertEquals(View.VISIBLE, t.getVisibility());
                assertEquals("SIM «МТС», слот 1: ✓ мелодия установлена\neSIM «Билайн», слот 2: ✓ мелодия установлена", t.getText().toString());
            });
        }
    }

    @Test
    public void simStatusReportsSlot2FailureAndEmptySlot() {
        givenLines(false);
        givenEnabledState("телефон не сохранил мелодию для этого слота");
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                String text = ((TextView) a.findViewById(R.id.simStatusText)).getText().toString();
                assertTrue(text, text.startsWith("SIM «МТС», слот 1: ✓ мелодия установлена\nСлот 2 сейчас пуст"));
                assertTrue(text, text.endsWith("Слот 2 (SIM 2 / eSIM): телефон не сохранил мелодию для этого слота"));
            });
        }
    }

    @Test
    public void simStatusHiddenWhenOptionOff() {
        AppState s = new AppState();
        s.applyAllSims = false;
        new StateRepository(new SharedPrefsStore(ctx)).save(s);
        try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
            sc.onActivity(a -> {
                assertFalse(((android.widget.CheckBox) a.findViewById(R.id.checkAllSims)).isChecked());
                assertEquals(View.GONE, a.findViewById(R.id.simStatusText).getVisibility());
            });
        }
    }
}
