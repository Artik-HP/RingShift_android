package app.ringshift.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.ringshift.data.MemoryStore;
import app.ringshift.data.StateRepository;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;

public class RingShiftControllerTest {
    private FakeApplier applier;
    private StateRepository repo;
    private RingShiftController c;
    private long clock;

    @Before
    public void setUp() {
        applier = new FakeApplier();
        repo = new StateRepository(new MemoryStore());
        clock = 100;
        c = new RingShiftController(repo, applier, new Random(42), () -> clock++);
    }

    private Track track(String id) {
        Track t = new Track(id, "content://media/" + id, id + ".mp3", id, "audio/mpeg", 1000, 5000, 1);
        applier.existing.add(t.uri);
        return t;
    }

    private void addTracks(String... ids) {
        List<Track> list = new ArrayList<>();
        for (String id : ids) {
            list.add(track(id));
        }
        c.addTracks(list);
    }

    private String currentUri() {
        return applier.current;
    }

    @Test
    public void pauseKeepsTheQueueAndExpiresWithoutOpeningTheApp() {
        addTracks("a", "b", "c");
        assertTrue(c.enable().ok);
        assertTrue(c.togglePause().ok);
        AppState paused = c.snapshot();
        assertTrue(paused.pausedUntil > clock);
        assertTrue(c.onIncomingCallEnded(true).ok);
        assertEquals("a", c.snapshot().currentId);
        assertEquals(paused.nextId, c.snapshot().nextId);
        assertTrue(c.advance().ok);
        assertEquals("b", c.snapshot().currentId);
        clock = paused.pausedUntil;
        assertTrue(c.onIncomingCallEnded(true).ok);
        assertEquals("c", c.snapshot().currentId);
    }

    @Test
    public void upgradeSyncsTheSecondSlotWithoutAdvancingOrOverwritingItsBackup() {
        addTracks("a", "b");
        assertTrue(c.enable().ok);
        AppState old = c.snapshot();
        old.sim2UsesSystemSetter = false;
        repo.save(old);
        applier.sim2 = "content://media/other";
        int writes = applier.sim2Calls;
        c.syncSecondSlotAfterUpgrade();
        c.syncSecondSlotAfterUpgrade();
        assertEquals(writes + 1, applier.sim2Calls);
        assertEquals("content://media/a", applier.sim2);
        assertEquals(old.rotations, c.snapshot().rotations);
        assertEquals(old.nextId, c.snapshot().nextId);
        assertTrue(c.disable().ok);
        assertEquals(old.original2Uri, applier.sim2);
    }

    @Test
    public void failedSecondSlotRestoreCanBeRetried() {
        addTracks("a");
        assertTrue(c.enable().ok);
        applier.failSim2 = true;
        assertFalse(c.disable().ok);
        assertTrue(c.snapshot().enabled);
        assertTrue(c.snapshot().original2Saved);
        List<Track> removed = new ArrayList<>();
        assertFalse(c.removeTrack("a", removed).ok);
        assertTrue(removed.isEmpty());
        assertNotNull(c.snapshot().find("a"));
        applier.failSim2 = false;
        assertTrue(c.disable().ok);
        assertEquals("content://settings/system/sim2_original", applier.sim2);
    }

    // ----------------------------------------------------------------- включение

    @Test
    public void enableWithoutTracksFails() {
        OpResult r = c.enable();
        assertFalse(r.ok);
        assertFalse(c.snapshot().enabled);
        assertEquals(0, applier.setCalls);
    }

    @Test
    public void enableWithoutWriteSettingsAsksForPermissionAndChangesNothing() {
        addTracks("a", "b");
        applier.canWrite = false;
        OpResult r = c.enable();
        assertFalse(r.ok);
        assertTrue(r.needsWriteSettings);
        AppState s = c.snapshot();
        assertFalse(s.enabled);
        assertFalse(s.originalSaved);
        assertEquals("content://settings/system/ringtone_original", applier.current);
    }

    @Test
    public void enableSavesOriginalAndAppliesFirstTrack() {
        addTracks("a", "b", "c");
        assertTrue(c.enable().ok);
        AppState s = c.snapshot();
        assertTrue(s.enabled);
        assertTrue(s.originalSaved);
        assertEquals("content://settings/system/ringtone_original", s.originalUri);
        assertEquals("a", s.currentId);
        assertEquals("b", s.nextId);
        assertEquals("content://media/a", currentUri());
    }

    @Test
    public void disableRestoresOriginalRingtone() {
        addTracks("a", "b");
        c.enable();
        c.advance();
        assertTrue(c.disable().ok);
        assertEquals("content://settings/system/ringtone_original", applier.current);
        AppState s = c.snapshot();
        assertFalse(s.enabled);
        assertFalse(s.originalSaved);
        assertNull(s.currentId);
    }

    @Test
    public void silentOriginalRingtoneIsRestoredAsSilent() {
        applier.current = null;
        addTracks("a", "b");
        c.enable();
        assertNotNull(applier.current);
        c.disable();
        assertNull(applier.current);
    }

    @Test
    public void disableWithRevokedPermissionKeepsRotationEnabledAndExplains() {
        addTracks("a", "b");
        c.enable();
        applier.canWrite = false;
        OpResult r = c.disable();
        assertFalse(r.ok);
        assertTrue(r.needsWriteSettings);
        AppState s = c.snapshot();
        assertTrue(s.enabled);
        assertTrue(s.originalSaved);
        // после возврата разрешения выключение проходит и оригинал восстанавливается
        applier.canWrite = true;
        assertTrue(c.disable().ok);
        assertEquals("content://settings/system/ringtone_original", applier.current);
    }

    @Test
    public void enableTwiceDoesNotOverwriteOriginalWithOurOwnTrack() {
        addTracks("a", "b");
        c.enable();
        c.enable();
        assertEquals("content://settings/system/ringtone_original", c.snapshot().originalUri);
    }

    // ----------------------------------------------------------------- ротация

    @Test
    public void sequentialRotationFollowsListAndWraps() {
        addTracks("a", "b", "c");
        c.enable();
        c.advance();
        assertEquals("b", c.snapshot().currentId);
        c.advance();
        assertEquals("c", c.snapshot().currentId);
        c.advance();
        assertEquals("a", c.snapshot().currentId);
        assertEquals("content://media/a", currentUri());
        assertEquals(4, c.snapshot().rotations);
    }

    @Test
    public void randomRotationNeverRepeatsImmediately() {
        addTracks("a", "b", "c", "d");
        c.setMode(Mode.RANDOM);
        c.enable();
        String prev = c.snapshot().currentId;
        for (int i = 0; i < 100; i++) {
            c.advance();
            AppState s = c.snapshot();
            assertNotEquals(prev, s.currentId);
            assertNotEquals("следующая не должна совпадать с текущей", s.currentId, s.nextId);
            prev = s.currentId;
        }
    }

    @Test
    public void displayedNextTrackIsExactlyTheOneThatGetsApplied() {
        addTracks("a", "b", "c", "d", "e");
        c.setMode(Mode.RANDOM);
        c.enable();
        for (int i = 0; i < 30; i++) {
            String promised = c.snapshot().nextId;
            c.advance();
            assertEquals(promised, c.snapshot().currentId);
        }
    }

    @Test
    public void rotationOnlyHappensWhenEnabled() {
        addTracks("a", "b");
        OpResult r = c.onIncomingCallEnded(true);
        assertFalse(r.ok);
        assertEquals(0, applier.setCalls);
    }

    @Test
    public void callEndedAnsweredRotates() {
        addTracks("a", "b");
        c.enable();
        c.onIncomingCallEnded(true);
        assertEquals("b", c.snapshot().currentId);
    }

    @Test
    public void unansweredCallRotatesByDefaultAndCanBeDisabled() {
        addTracks("a", "b", "c");
        c.enable();
        c.onIncomingCallEnded(false);
        assertEquals("b", c.snapshot().currentId);
        c.setRotateOnUnanswered(false);
        c.onIncomingCallEnded(false);
        assertEquals("b", c.snapshot().currentId);
        c.onIncomingCallEnded(true);
        assertEquals("c", c.snapshot().currentId);
    }

    @Test
    public void singleTrackKeepsWorkingWithoutErrors() {
        addTracks("a");
        assertTrue(c.enable().ok);
        assertTrue(c.advance().ok);
        assertEquals("a", c.snapshot().currentId);
    }

    @Test
    public void revokedPermissionDuringRotationKeepsStateAndRecordsError() {
        addTracks("a", "b");
        c.enable();
        applier.canWrite = false;
        OpResult r = c.advance();
        assertFalse(r.ok);
        assertTrue(r.needsWriteSettings);
        AppState s = c.snapshot();
        assertEquals("a", s.currentId);
        assertNotNull(s.lastError);
        // разрешение вернули — всё продолжает работать с того же места
        applier.canWrite = true;
        assertTrue(c.advance().ok);
        assertEquals("b", c.snapshot().currentId);
    }

    @Test
    public void missingFileIsSkippedAndRemoved() {
        addTracks("a", "b", "c");
        c.enable();
        applier.existing.remove("content://media/b");
        OpResult r = c.advance();
        assertTrue(r.ok);
        AppState s = c.snapshot();
        assertEquals("c", s.currentId);
        assertNull(s.find("b"));
        assertNotNull(s.lastError);
    }

    @Test
    public void allFilesMissingDisablesAndRestoresOriginal() {
        addTracks("a", "b");
        c.enable();
        applier.existing.clear();
        OpResult r = c.advance();
        assertFalse(r.ok);
        AppState s = c.snapshot();
        assertFalse(s.enabled);
        assertEquals("content://settings/system/ringtone_original", applier.current);
    }

    @Test
    public void systemRejectedTrackIsSkipped() {
        addTracks("a", "b", "c");
        c.enable();
        applier.rejected.add("content://media/b");
        OpResult r = c.advance();
        assertTrue(r.ok);
        assertEquals("c", c.snapshot().currentId);
        assertNotNull(c.snapshot().find("b")); // не удаляем: файл цел, просто система его не приняла
    }

    @Test
    public void everyTrackRejectedFailsGracefully() {
        addTracks("a", "b");
        c.enable();
        applier.rejected.add("content://media/a");
        applier.rejected.add("content://media/b");
        OpResult r = c.advance();
        assertFalse(r.ok);
        assertTrue(c.snapshot().enabled);
    }

    // ----------------------------------------------------------------- управление списком

    @Test
    public void duplicateUriIsNotAddedTwice() {
        addTracks("a");
        addTracks("a");
        assertEquals(1, c.snapshot().tracks.size());
    }

    @Test
    public void removingCurrentTrackSwitchesToNext() {
        addTracks("a", "b", "c");
        c.enable();
        List<Track> removed = new ArrayList<>();
        OpResult r = c.removeTrack("a", removed);
        assertTrue(r.ok);
        assertEquals(1, removed.size());
        AppState s = c.snapshot();
        assertEquals("b", s.currentId);
        assertEquals("c", s.nextId);
        assertEquals("content://media/b", applier.current);
    }

    @Test
    public void removingNextTrackRecomputesNext() {
        addTracks("a", "b", "c");
        c.enable();
        c.removeTrack("b", null);
        AppState s = c.snapshot();
        assertEquals("a", s.currentId);
        assertEquals("c", s.nextId);
    }

    @Test
    public void removingLastTrackDisablesAndRestoresOriginal() {
        addTracks("a");
        c.enable();
        OpResult r = c.removeTrack("a", null);
        assertTrue(r.ok);
        assertFalse(c.snapshot().enabled);
        assertEquals("content://settings/system/ringtone_original", applier.current);
    }

    @Test
    public void removingTrackWhileDisabledOnlyEditsList() {
        addTracks("a", "b");
        c.removeTrack("a", null);
        assertEquals(1, c.snapshot().tracks.size());
        assertEquals(0, applier.setCalls);
    }

    @Test
    public void removeUnknownTrackFails() {
        assertFalse(c.removeTrack("nope", null).ok);
    }

    @Test
    public void addingTrackWhileEnabledKeepsNextValid() {
        addTracks("a");
        c.enable();
        addTracks("b");
        AppState s = c.snapshot();
        assertEquals("a", s.currentId);
        assertEquals("b", s.nextId);
    }

    @Test
    public void setCurrentAppliesChosenTrackAndRecomputesNext() {
        addTracks("a", "b", "c");
        c.enable();
        assertTrue(c.setCurrent("c").ok);
        AppState s = c.snapshot();
        assertEquals("c", s.currentId);
        assertEquals("a", s.nextId);
        assertEquals("content://media/c", applier.current);
    }

    @Test
    public void setCurrentRequiresEnabledRotation() {
        addTracks("a", "b");
        assertFalse(c.setCurrent("b").ok);
        assertEquals(0, applier.setCalls);
    }

    @Test
    public void changingModeWhileEnabledRecomputesNext() {
        addTracks("a", "b", "c", "d");
        c.enable();
        c.setMode(Mode.RANDOM);
        AppState s = c.snapshot();
        assertEquals(Mode.RANDOM, s.mode);
        assertNotEquals(s.currentId, s.nextId);
        assertNotNull(s.find(s.nextId));
    }

    // ----------------------------------------------------------------- все SIM: слот 2 (SIM 2 / eSIM, Samsung)

    @Test
    public void allSimsAreOnByDefaultAndSlot2FollowsRotation() {
        addTracks("a", "b");
        assertTrue(c.snapshot().applyAllSims);
        c.enable();
        assertEquals("content://media/a", applier.current);
        assertEquals("content://media/a", applier.sim2);
        c.advance();
        assertEquals("content://media/b", applier.current);
        assertEquals("content://media/b", applier.sim2);
        AppState s = c.snapshot();
        assertTrue(s.sim2CheckedAt > 0);
        assertNull(s.sim2Error);
        assertNull(s.lastError);
    }

    @Test
    public void slot2IsRestoredOnDisableAndStatusCleared() {
        addTracks("a", "b");
        c.enable();
        c.advance();
        c.disable();
        assertEquals("content://settings/system/sim2_original", applier.sim2);
        assertEquals("content://settings/system/ringtone_original", applier.current);
        AppState s = c.snapshot();
        assertEquals(0, s.sim2CheckedAt);
        assertNull(s.sim2Error);
        assertFalse(s.original2Saved);
    }

    @Test
    public void slot2FailureDoesNotBreakSlot1AndIsReported() {
        addTracks("a", "b");
        applier.failSim2 = true;
        assertTrue(c.enable().ok);
        assertTrue(c.advance().ok);
        AppState s = c.snapshot();
        assertEquals("b", s.currentId);
        assertEquals("content://media/b", applier.current);
        assertTrue("опция не выключается сама", s.applyAllSims);
        assertEquals("sim2 недоступна", s.sim2Error);
        assertTrue(s.sim2CheckedAt > 0);
        assertEquals("SIM 2 / eSIM: sim2 недоступна", s.lastError);
    }

    @Test
    public void slot2RecoversAfterTransientFailure() {
        addTracks("a", "b", "c");
        applier.failSim2 = true;
        c.enable();
        assertNotNull(c.snapshot().sim2Error);
        applier.failSim2 = false;
        c.advance();
        AppState s = c.snapshot();
        assertNull(s.sim2Error);
        assertNull(s.lastError);
        assertEquals(applier.current, applier.sim2);
    }

    @Test
    public void slot2IsUntouchedWhenUserTurnsOptionOff() {
        addTracks("a", "b");
        c.setApplyAllSims(false);
        c.enable();
        c.advance();
        c.disable();
        assertEquals(0, applier.sim2Calls);
        assertEquals("content://settings/system/sim2_original", applier.sim2);
    }

    @Test
    public void togglingAllSimsWhileEnabledRestoresAndReapplies() {
        addTracks("a", "b");
        c.enable();
        assertEquals("content://media/a", applier.sim2);
        assertTrue(c.setApplyAllSims(false).ok);
        assertEquals("content://settings/system/sim2_original", applier.sim2);
        assertEquals(0, c.snapshot().sim2CheckedAt);
        assertEquals("content://media/a", applier.current);
        assertTrue(c.setApplyAllSims(true).ok);
        assertEquals("content://media/a", applier.sim2);
        assertNull(c.snapshot().sim2Error);
    }

    @Test
    public void turningAllSimsOnReportsFailureButKeepsOption() {
        addTracks("a", "b");
        c.setApplyAllSims(false);
        c.enable();
        applier.failSim2 = true;
        OpResult r = c.setApplyAllSims(true);
        assertFalse(r.ok);
        assertEquals("SIM 2 / eSIM: sim2 недоступна", r.message);
        AppState s = c.snapshot();
        assertTrue(s.applyAllSims);
        assertEquals("sim2 недоступна", s.sim2Error);
        applier.failSim2 = false;
        c.disable();
        assertEquals("исходная мелодия слота 2 возвращается", "content://settings/system/sim2_original", applier.sim2);
    }

    // ----------------------------------------------------------------- устойчивость

    @Test
    public void stateSurvivesRestartOfController() {
        addTracks("a", "b", "c");
        c.setMode(Mode.RANDOM);
        c.enable();
        c.advance();
        AppState before = c.snapshot();
        RingShiftController reborn = new RingShiftController(repo, applier, new Random(1), () -> clock++);
        AppState after = reborn.snapshot();
        assertEquals(before.currentId, after.currentId);
        assertEquals(before.nextId, after.nextId);
        assertEquals(before.mode, after.mode);
        assertEquals(Arrays.asList("a", "b", "c"), reborn.trackIds());
        assertTrue(after.enabled);
    }

    @Test
    public void repeatedCallEndsAreAppliedExactlyOnceEach() {
        addTracks("a", "b", "c");
        c.enable();
        int before = applier.setCalls;
        for (int i = 0; i < 6; i++) {
            c.onIncomingCallEnded(true);
        }
        assertEquals(before + 6, applier.setCalls);
        assertEquals("a", c.snapshot().currentId);
    }
}
