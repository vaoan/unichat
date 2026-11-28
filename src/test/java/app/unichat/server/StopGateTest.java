package app.unichat.server;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** LocalServer's stop: what waits for the watchdog runs without the server's lock, and a round's starts give up once it began. */
class StopGateTest {
    private final Object serversLock = new Object();
    private final StopGate gate = new StopGate(serversLock);

    /** Quitting held the server's lock while it waited for the watchdog's round, which waited for that lock: it never ended. */
    @Test
    void theWaitForTheWatchdogRunsWithoutTheLockAndTheRestWithIt() {
        List<String> held = new CopyOnWriteArrayList<>();
        gate.stop(() -> held.add("watchdog " + Thread.holdsLock(serversLock)), () -> held.add("rest " + Thread.holdsLock(serversLock)));
        assertEquals(List.of("watchdog false", "rest true"), held);
        assertTrue(gate.stopping());
    }

    /** A session brought back by the round gives up once a stop began, before the lock and while it waited for it. */
    @Test
    void aRoundsStartGivesUpOnceAStopBegan() throws Exception {
        List<String> ran = new CopyOnWriteArrayList<>();
        gate.unlessStopping(() -> ran.add("before the stop"));
        assertEquals(List.of("before the stop"), ran);

        CountDownLatch waiting = new CountDownLatch(1);
        CompletableFuture<Void> round;
        synchronized (serversLock) { // a sign-in holding the lock while the round asks for it
            round = CompletableFuture.runAsync(() -> {
                waiting.countDown();
                gate.unlessStopping(() -> ran.add("while stopping"));
            });
            waiting.await();
            gate.stop(() -> { }, () -> { }); // reentrant here: the test holds the lock already
        }
        round.get();
        gate.unlessStopping(() -> ran.add("after"));
        assertEquals(List.of("before the stop"), ran);

        gate.open();
        gate.unlessStopping(() -> ran.add("started again"));
        assertEquals(List.of("before the stop", "started again"), ran);
        assertFalse(gate.stopping());
    }
}
