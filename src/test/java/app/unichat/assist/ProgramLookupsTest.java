package app.unichat.assist;

import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Where the AI programs are is looked up once, then again at most once a minute and never on the asking thread (each a
 * login shell when not found, and the box's drawing asks).
 */
final class ProgramLookupsTest {
    private final AtomicInteger looked = new AtomicInteger();
    private final AtomicLong now = new AtomicLong(1_000);
    private final AtomicReference<@Nullable Path> there = new AtomicReference<>();
    /** What was sent to look again in the background, run only when the test says. */
    private final Queue<Runnable> later = new ArrayDeque<>();
    private final ProgramLookups lookups = new ProgramLookups(e -> {
        looked.incrementAndGet();
        return there.get();
    }, now::get, later::add);

    @Test
    void oneNotFoundIsLookedUpAgainAfterAMinuteInTheBackground(@TempDir Path dir) throws Exception {
        for (int i = 0; i < 100; i++) assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(1, looked.get(), "a hundred draws, one lookup");
        now.addAndGet(ProgramLookups.FRESH.toMillis() - 1);
        assertNull(lookups.find(AiEngine.CLAUDE));
        assertTrue(later.isEmpty(), "not a minute yet");
        Path claude = Files.createFile(dir.resolve("claude"));
        assertTrue(claude.toFile().setExecutable(true));
        there.set(claude);
        now.incrementAndGet();
        assertNull(lookups.find(AiEngine.CLAUDE), "the last answer at once, never a lookup on the asking thread");
        assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(1, later.size(), "looked up again once, however many ask meanwhile");
        assertEquals(1, looked.get());
        app.unichat.Present.of(later.poll()).run();
        assertEquals(2, looked.get());
        assertEquals(claude, lookups.find(AiEngine.CLAUDE), "installed meanwhile, it's found a minute later at most");
        there.set(null);
        assertNull(lookups.find(AiEngine.CODEX), "each program its own: Claude's answer isn't Codex's");
        assertEquals(3, looked.get(), "and its own lookup");
    }

    @Test
    void oneFoundIsNeverNamedOnceItsFileIsGone(@TempDir Path dir) throws Exception {
        Path claude = Files.createFile(dir.resolve("claude"));
        assertTrue(claude.toFile().setExecutable(true));
        there.set(claude);
        assertEquals(claude, lookups.find(AiEngine.CLAUDE));
        assertEquals(claude, lookups.find(AiEngine.CLAUDE));
        assertEquals(1, looked.get());
        Files.delete(claude);
        there.set(null);
        assertNull(lookups.find(AiEngine.CLAUDE), "uninstalled: not named as there, at once");
        assertEquals(1, later.size(), "and looked up again in the background");
        app.unichat.Present.of(later.poll()).run();
        assertNull(lookups.find(AiEngine.CLAUDE));
        assertEquals(2, looked.get());
    }

    /** Two asking at once before any answer: one looks, the other waits for that answer instead of a shell of its own. */
    @Test
    void twoAskingFirstMakeOneLookup() throws Exception {
        CountDownLatch looking = new CountDownLatch(1);
        CountDownLatch answer = new CountDownLatch(1);
        AtomicInteger slow = new AtomicInteger();
        ProgramLookups once = new ProgramLookups(e -> {
            slow.incrementAndGet();
            looking.countDown();
            try {
                assertTrue(answer.await(10, TimeUnit.SECONDS)); // lesson-ok: test-timed-wait (the test lets it go)
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return null;
        }, now::get, later::add);
        Thread first = new Thread(() -> once.find(AiEngine.CLAUDE));
        Thread second = new Thread(() -> once.find(AiEngine.CLAUDE));
        first.start();
        assertTrue(looking.await(10, TimeUnit.SECONDS)); // lesson-ok: test-timed-wait (the first is looking)
        second.start();
        answer.countDown();
        first.join(10_000);
        second.join(10_000);
        assertEquals(1, slow.get());
    }
}
