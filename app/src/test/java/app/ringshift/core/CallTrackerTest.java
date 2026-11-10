package app.ringshift.core;

import static app.ringshift.core.CallTracker.IDLE;
import static app.ringshift.core.CallTracker.OFFHOOK;
import static app.ringshift.core.CallTracker.RINGING;
import static org.junit.Assert.assertEquals;

import app.ringshift.core.CallTracker.Outcome;
import app.ringshift.data.MemoryStore;

import org.junit.Before;
import org.junit.Test;

public class CallTrackerTest {
    private static final String SIM1 = "1:0";
    private static final String SIM2 = "2:1";
    private MemoryStore store;
    private CallTracker t;
    private long now;

    @Before
    public void setUp() {
        store = new MemoryStore();
        t = new CallTracker(store);
        now = 1_000_000L;
    }

    private Outcome ev(String state) {
        return ev(state, SIM1);
    }

    private Outcome ev(String state, String src) {
        now += 1000;
        return t.onState(state, src, now, 5);
    }

    @Test
    public void answeredIncomingCall() {
        assertEquals(Outcome.NONE, ev(RINGING));
        assertEquals(Outcome.NONE, ev(OFFHOOK));
        assertEquals(Outcome.ANSWERED, ev(IDLE));
    }

    @Test
    public void missedOrRejectedCallIsUnanswered() {
        assertEquals(Outcome.NONE, ev(RINGING));
        assertEquals(Outcome.UNANSWERED, ev(IDLE));
    }

    @Test
    public void outgoingCallDoesNotRotate() {
        assertEquals(Outcome.NONE, ev(OFFHOOK));
        assertEquals(Outcome.NONE, ev(IDLE));
    }

    @Test
    public void duplicateEventsAreIgnored() {
        assertEquals(Outcome.NONE, ev(RINGING));
        assertEquals(Outcome.NONE, ev(RINGING));
        assertEquals(Outcome.NONE, ev(RINGING));
        assertEquals(Outcome.NONE, ev(OFFHOOK));
        assertEquals(Outcome.NONE, ev(OFFHOOK));
        assertEquals(Outcome.ANSWERED, ev(IDLE));
        assertEquals(Outcome.NONE, ev(IDLE));
        assertEquals(Outcome.NONE, ev(IDLE));
    }

    @Test
    public void idleWithoutAnyCallDoesNothing() {
        assertEquals(Outcome.NONE, ev(IDLE));
        assertEquals(Outcome.NONE, ev(IDLE));
    }

    @Test
    public void twoSeparateCallsGiveTwoOutcomes() {
        ev(RINGING);
        assertEquals(Outcome.UNANSWERED, ev(IDLE));
        ev(RINGING);
        ev(OFFHOOK);
        assertEquals(Outcome.ANSWERED, ev(IDLE));
    }

    @Test
    public void callWaitingRotatesOnceWhenEverythingEnds() {
        ev(OFFHOOK);                                   // идёт разговор
        assertEquals(Outcome.NONE, ev(RINGING));       // второй входящий
        assertEquals(Outcome.NONE, ev(OFFHOOK));       // принят/отклонён — снова разговор
        assertEquals(Outcome.ANSWERED, ev(IDLE));      // всё закончено — одна смена
    }

    @Test
    public void missedCallWhileOutgoingStillCountsOnce() {
        ev(OFFHOOK);
        ev(RINGING);
        ev(OFFHOOK);
        assertEquals(Outcome.ANSWERED, ev(IDLE));
        assertEquals(Outcome.NONE, ev(IDLE));
    }

    @Test
    public void dualSimIdleFromOtherSimDoesNotEndRingingCall() {
        ev(RINGING, SIM1);
        assertEquals(Outcome.NONE, ev(IDLE, SIM2));   // вторая SIM «свободна» — звонок на первой продолжается
        assertEquals(Outcome.NONE, ev(OFFHOOK, SIM1));
        assertEquals(Outcome.NONE, ev(IDLE, SIM2));
        assertEquals(Outcome.ANSWERED, ev(IDLE, SIM1));
    }

    @Test
    public void dualSimBothReportRingingOnce() {
        assertEquals(Outcome.NONE, ev(RINGING, SIM1));
        assertEquals(Outcome.NONE, ev(RINGING, SIM2));
        assertEquals(Outcome.NONE, ev(IDLE, SIM1));
        assertEquals(Outcome.UNANSWERED, ev(IDLE, SIM2));
    }

    @Test
    public void stateSurvivesProcessDeath() {
        ev(RINGING);
        CallTracker reborn = new CallTracker(store); // тот же диск, новый «процесс»
        now += 1000;
        assertEquals(Outcome.UNANSWERED, reborn.onState(IDLE, SIM1, now, 5));
    }

    @Test
    public void staleRingingIsExpired() {
        ev(RINGING);
        now += CallTracker.RINGING_TTL_MS + 5000;  // событие IDLE потерялось
        // новый звонок: старый RINGING уже не считается, новый цикл чистый
        assertEquals(Outcome.NONE, t.onState(RINGING, SIM1, now, 5));
        now += 2000;
        assertEquals(Outcome.UNANSWERED, t.onState(IDLE, SIM1, now, 5));
    }

    @Test
    public void rebootResetsStaleState() {
        ev(RINGING);
        now += 1000;
        // после перезагрузки (другой bootId) состояние сбрасывается, IDLE без звонка ничего не даёт
        assertEquals(Outcome.NONE, t.onState(IDLE, SIM1, now, 6));
    }

    @Test
    public void unknownStatesAreIgnored() {
        assertEquals(Outcome.NONE, t.onState("WHATEVER", SIM1, now, 5));
        assertEquals(Outcome.NONE, t.onState(null, SIM1, now, 5));
    }

    @Test
    public void clockGoingBackwardsDoesNotBreakTracking() {
        t.onState(RINGING, SIM1, 5_000_000L, 5);
        assertEquals(Outcome.NONE, t.onState(OFFHOOK, SIM1, 1_000L, 5));
        assertEquals(Outcome.ANSWERED, t.onState(IDLE, SIM1, 2_000L, 5));
    }
}
