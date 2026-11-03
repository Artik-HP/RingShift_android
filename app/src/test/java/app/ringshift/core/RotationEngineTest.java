package app.ringshift.core;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public class RotationEngineTest {
    private static final List<String> IDS = Arrays.asList("a", "b", "c", "d");

    @Test
    public void emptyListGivesNull() {
        assertNull(RotationEngine.pickNext(new ArrayList<>(), null, Mode.SEQUENTIAL, new ArrayList<>(), new Random(1)));
        assertNull(RotationEngine.pickNext(new ArrayList<>(), "x", Mode.RANDOM, new ArrayList<>(), new Random(1)));
    }

    @Test
    public void sequentialWalksAndWraps() {
        List<String> bag = new ArrayList<>();
        Random r = new Random(1);
        assertEquals("a", RotationEngine.pickNext(IDS, null, Mode.SEQUENTIAL, bag, r));
        assertEquals("b", RotationEngine.pickNext(IDS, "a", Mode.SEQUENTIAL, bag, r));
        assertEquals("d", RotationEngine.pickNext(IDS, "c", Mode.SEQUENTIAL, bag, r));
        assertEquals("a", RotationEngine.pickNext(IDS, "d", Mode.SEQUENTIAL, bag, r));
    }

    @Test
    public void sequentialWithUnknownCurrentStartsFromBeginning() {
        assertEquals("a", RotationEngine.pickNext(IDS, "deleted", Mode.SEQUENTIAL, new ArrayList<>(), new Random(1)));
    }

    @Test
    public void singleTrackRepeatsBecauseThereIsNoAlternative() {
        List<String> one = Arrays.asList("only");
        assertEquals("only", RotationEngine.pickNext(one, "only", Mode.SEQUENTIAL, new ArrayList<>(), new Random(1)));
        assertEquals("only", RotationEngine.pickNext(one, "only", Mode.RANDOM, new ArrayList<>(), new Random(1)));
    }

    @Test
    public void randomNeverRepeatsImmediatelyAcrossManySeeds() {
        for (long seed = 0; seed < 300; seed++) {
            Random r = new Random(seed);
            List<String> bag = new ArrayList<>();
            String current = null;
            for (int i = 0; i < 60; i++) {
                String next = RotationEngine.pickNext(IDS, current, Mode.RANDOM, bag, r);
                assertNotEquals("seed " + seed + " step " + i, current, next);
                current = next;
            }
        }
    }

    @Test
    public void randomPlaysEveryTrackOncePerCycle() {
        Random r = new Random(7);
        List<String> bag = new ArrayList<>();
        Set<String> cycle = new HashSet<>();
        String current = null;
        for (int i = 0; i < IDS.size(); i++) {
            current = RotationEngine.pickNext(IDS, current, Mode.RANDOM, bag, r);
            assertTrue("повтор внутри круга: " + current, cycle.add(current));
        }
        assertEquals(new HashSet<>(IDS), cycle);
    }

    @Test
    public void twoTracksAlternateInRandomMode() {
        List<String> two = Arrays.asList("x", "y");
        Random r = new Random(3);
        List<String> bag = new ArrayList<>();
        String current = null;
        String prev = null;
        for (int i = 0; i < 20; i++) {
            current = RotationEngine.pickNext(two, current, Mode.RANDOM, bag, r);
            assertNotEquals(prev, current);
            prev = current;
        }
    }

    @Test
    public void randomDropsRemovedTracksFromBag() {
        List<String> bag = new ArrayList<>(Arrays.asList("a", "gone", "c"));
        String next = RotationEngine.pickNext(Arrays.asList("a", "b", "c"), "b", Mode.RANDOM, bag, new Random(1));
        assertTrue(next.equals("a") || next.equals("c"));
        assertTrue(!bag.contains("gone"));
    }
}
