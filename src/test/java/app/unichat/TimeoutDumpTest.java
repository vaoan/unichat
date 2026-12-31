package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtensionContext;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A test out of time says where every thread is; any other failure goes as it came, nothing printed. */
class TimeoutDumpTest {
    private static final ExtensionContext CONTEXT = (ExtensionContext) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
            new Class<?>[] {ExtensionContext.class}, (proxy, method, args) -> method.getName().equals("getDisplayName") ? "withVault()" : null);

    @Test
    void outOfTimeEveryThreadIsPrinted() throws Exception {
        CountDownLatch stuck = new CountDownLatch(1);
        Thread waiting = new Thread(() -> {
            try {
                stuck.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }, "stuck-in-withVault");
        waiting.setDaemon(true);
        waiting.start();
        while (waiting.getState() != Thread.State.WAITING) Thread.onSpinWait(); // parked in the latch: the dump shows it there
        try {
            ByteArrayOutputStream said = new ByteArrayOutputStream();
            TimeoutException late = new TimeoutException("withVault() timed out after 3 minutes");
            assertSame(late, TimeoutDump.dumped(CONTEXT, late, new PrintStream(said, true, StandardCharsets.UTF_8)));
            String dump = said.toString(StandardCharsets.UTF_8);
            assertTrue(dump.startsWith("Out of time: withVault() (withVault() timed out after 3 minutes)"), dump);
            assertTrue(dump.contains("\"stuck-in-withVault\""), "the stuck thread, by name: " + dump);
            assertTrue(dump.contains("CountDownLatch.await"), "and where it waits");
        } finally {
            stuck.countDown();
        }
    }

    @Test
    void anyOtherFailureIsLeftAloneAndThePreemptiveLimitIsTheLimits() {
        ByteArrayOutputStream said = new ByteArrayOutputStream();
        AssertionError failed = new AssertionError("expected 1");
        assertSame(failed, TimeoutDump.dumped(CONTEXT, failed, new PrintStream(said, true, StandardCharsets.UTF_8)));
        assertEquals("", said.toString(StandardCharsets.UTF_8));
        AssertionError late = new AssertionError("execution timed out after 180000 ms");
        assertSame(late, TimeoutDump.dumped(CONTEXT, late, new PrintStream(said, true, StandardCharsets.UTF_8)));
        assertTrue(said.toString(StandardCharsets.UTF_8).startsWith("Out of time"), "the separate thread's limit says it this way");
    }
}
