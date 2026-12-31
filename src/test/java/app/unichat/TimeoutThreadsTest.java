package app.unichat;

import org.junit.jupiter.api.Test;

import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TimeoutThreadsTest {
    @Test
    void theDumpNamesEveryThreadWithItsStack() {
        String dump = TimeoutThreads.dump("someTest()");
        assertTrue(dump.startsWith("TimeoutThreads: every thread as someTest() ran out of time"), dump);
        assertTrue(dump.contains("\"" + Thread.currentThread().getName() + "\" RUNNABLE\n\tat "), "this thread, running, with its stack: " + dump);
    }

    @Test
    void whatWasThrownIsGivenBackAsItWas() {
        TimeoutException timedOut = new TimeoutException("timed out");
        IllegalStateException other = new IllegalStateException("not a timeout");
        assertSame(timedOut, TimeoutThreads.said("someTest()", timedOut));
        assertSame(other, TimeoutThreads.said("someTest()", other));
    }
}
