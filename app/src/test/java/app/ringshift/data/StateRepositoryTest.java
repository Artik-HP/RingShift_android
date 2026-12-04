package app.ringshift.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import app.ringshift.core.AppState;
import app.ringshift.core.Mode;
import app.ringshift.core.Track;

import org.junit.Test;

public class StateRepositoryTest {
    @Test
    public void emptyStoreGivesDefaults() {
        AppState s = new StateRepository(new MemoryStore()).load();
        assertFalse(s.enabled);
        assertTrue(s.tracks.isEmpty());
        assertTrue(s.rotateOnUnanswered);
        assertTrue("все SIM включены по умолчанию", s.applyAllSims);
        assertEquals(0, s.sim2CheckedAt);
        assertNull(s.sim2Error);
        assertEquals(Mode.SEQUENTIAL, s.mode);
    }

    @Test
    public void roundTripKeepsEverything() {
        MemoryStore store = new MemoryStore();
        StateRepository repo = new StateRepository(store);
        AppState s = new AppState();
        s.tracks.add(new Track("1", "content://m/1", "Привет.mp3", "Привет", "audio/mpeg", 123, 4567, 89));
        s.enabled = true;
        s.mode = Mode.RANDOM;
        s.rotateOnUnanswered = false;
        s.applyAllSims = false;
        s.sim2CheckedAt = 55;
        s.sim2Error = "запрещено";
        s.currentId = "1";
        s.bag.add("1");
        s.originalSaved = true;
        s.originalUri = null; // «без звука»
        s.original2Saved = true;
        s.original2Uri = "content://x";
        s.lastChangeAt = 99;
        s.rotations = 7;
        s.lastError = "ошибка";
        repo.save(s);

        AppState r = new StateRepository(store).load();
        assertEquals(1, r.tracks.size());
        assertEquals("Привет", r.tracks.get(0).title);
        assertEquals(4567, r.tracks.get(0).durationMs);
        assertTrue(r.enabled);
        assertEquals(Mode.RANDOM, r.mode);
        assertFalse(r.rotateOnUnanswered);
        assertFalse(r.applyAllSims);
        assertEquals(55, r.sim2CheckedAt);
        assertEquals("запрещено", r.sim2Error);
        assertEquals("1", r.currentId);
        assertNull(r.nextId);
        assertEquals(1, r.bag.size());
        assertTrue(r.originalSaved);
        assertNull(r.originalUri);
        assertEquals("content://x", r.original2Uri);
        assertEquals(7, r.rotations);
        assertEquals("ошибка", r.lastError);
    }

    @Test
    public void corruptedJsonFallsBackToDefaultsInsteadOfCrashing() {
        MemoryStore store = new MemoryStore();
        store.edit().putString("state_v1", "{не json").commit();
        AppState s = new StateRepository(store).load();
        assertFalse(s.enabled);
        assertTrue(s.tracks.isEmpty());
    }

    @Test
    public void brokenTrackEntryIsSkippedOthersSurvive() {
        MemoryStore store = new MemoryStore();
        store.edit().putString("state_v1",
                "{\"tracks\":[{\"nope\":1},{\"id\":\"ok\",\"uri\":\"content://m/ok\"}],\"enabled\":true}").commit();
        AppState s = new StateRepository(store).load();
        assertEquals(1, s.tracks.size());
        assertEquals("ok", s.tracks.get(0).id);
        assertTrue(s.enabled);
    }

    @Test
    public void oldSim2FlagFromVersion1DoesNotDisableAllSims() {
        MemoryStore store = new MemoryStore();
        store.edit().putString("state_v1", "{\"tracks\":[],\"sim2\":false,\"enabled\":true}").commit();
        AppState s = new StateRepository(store).load();
        assertTrue(s.enabled);
        assertTrue(s.applyAllSims);
    }
}
