package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A worker of an object's own holds its thread only while it has work: one left unstopped (a service a test never
 * stopped, hundreds of them) holds none, where the process can have only so many (2048 on macOS).
 */
class ThreadsTest {
    @Test
    void oneWorkerDoesItsWorkInOrderAndLetsItsThreadGoWhenIdle() throws Exception {
        ExecutorService one = Threads.one("t-one"); // NOPMD: CloseResource, shut down below
        List<Integer> done = new CopyOnWriteArrayList<>();
        for (int i = 0; i < 50; i++) {
            int n = i;
            one.execute(() -> done.add(n));
        }
        one.submit(() -> { }).get(); // after every one before it
        one.shutdown();
        assertEquals(java.util.stream.IntStream.range(0, 50).boxed().toList(), done, "in order, one at a time");
        ThreadPoolExecutor pool = (ThreadPoolExecutor) Threads.one("t-idle"); // NOPMD: CloseResource, never given work: no thread to end
        assertEquals(1, pool.getMaximumPoolSize());
        assertTrue(pool.allowsCoreThreadTimeOut(), "its thread ends when idle");
        assertTrue(pool.getThreadFactory().newThread(() -> { }).isDaemon());
    }

    @Test
    void oneTimerLetsItsThreadGoWhenIdle() throws Exception {
        ScheduledExecutorService timer = Threads.oneTimer("t-timer"); // NOPMD: CloseResource, shut down below
        assertEquals("later", timer.schedule(() -> "later", 0, TimeUnit.MILLISECONDS).get());
        ScheduledThreadPoolExecutor pool = (ScheduledThreadPoolExecutor) timer; // NOPMD: CloseResource, the same timer
        assertTrue(pool.allowsCoreThreadTimeOut(), "its thread ends when idle");
        assertTrue(pool.getRemoveOnCancelPolicy(), "a task cancelled holds nothing");
        timer.shutdown();
    }
}
