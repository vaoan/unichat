package app.unichat.server;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Waiting for a process to answer, on a clock the test moves: no real pause. */
class WaitingTest {
    private final AtomicLong clock = new AtomicLong();
    private final AtomicInteger asked = new AtomicInteger();
    private final Waiting.Pause moves = d -> clock.addAndGet(d.toNanos());

    private boolean until(int answersAt, java.util.function.BooleanSupplier alive) throws InterruptedException {
        return Waiting.until(() -> asked.incrementAndGet() >= answersAt, alive, Duration.ofSeconds(10), Duration.ofSeconds(1),
                moves, clock::get);
    }

    @Test
    void itAnswersInTime() throws InterruptedException {
        assertTrue(until(3, () -> true));
        assertEquals(3, asked.get());
        assertEquals(Duration.ofSeconds(2).toNanos(), clock.get(), "a pause between each ask");
    }

    @Test
    void aProcessThatEndedIsNotWaitedFor() throws InterruptedException {
        assertFalse(until(Integer.MAX_VALUE, () -> false));
        assertEquals(1, asked.get(), "given up at once, not after the limit");
        assertEquals(0, clock.get());
    }

    @Test
    void itGivesUpAfterTheLimit() throws InterruptedException {
        assertFalse(until(Integer.MAX_VALUE, () -> true));
        assertEquals(11, asked.get(), "asked at 0..10 s, then no more");
    }

    /** A homeserver that died is started again by the supervisor: waited for through its restarts, not after them. */
    @Test
    void aHomeserverThatKeepsEndingIsGivenUpOn() {
        assertTrue(LocalServer.mayStillAnswer(true, 5), "running: it may answer");
        assertTrue(LocalServer.mayStillAnswer(false, 0), "ended once: the supervisor starts it again");
        assertFalse(LocalServer.mayStillAnswer(false, LocalServer.HOMESERVER_RESTARTS), "ended after its restarts: it won't");
    }
}
