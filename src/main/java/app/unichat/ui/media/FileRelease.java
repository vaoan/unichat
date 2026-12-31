package app.unichat.ui.media;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Has the files of disposed players closed on Windows: JavaFX leaves its reader of a player's file to be collected,
 * never closes it, and Windows keeps the file open till then (CI's runner: 40 of 40 still held three seconds on, all
 * released by a collection then and there), so the person's files couldn't be deleted or replaced. One collection
 * once players stop being disposed for {@link #QUIET}: scrolling past clip after clip costs one, not one each (the
 * window's G1 collects concurrently when asked, {@code -XX:+ExplicitGCInvokesConcurrent}, package.ps1).
 */
final class FileRelease {
    /** How long after the last dispose the collection comes. */
    static final Duration QUIET = Duration.ofSeconds(2);
    /** The longest a dispose waits for its collection, however many come after it (a long fast scroll). */
    static final Duration AT_MOST = Duration.ofSeconds(10);

    /** Where the collection waits: one cancelled leaves it (one waiting, whatever was cancelled before it). */
    private static final ScheduledThreadPoolExecutor LATER = later();
    private static final AtomicInteger COLLECTIONS = new AtomicInteger();
    private static Duration quiet = QUIET;
    private static Duration atMost = AT_MOST;
    private static @Nullable ScheduledFuture<?> pending;
    /** When the first dispose still waiting for the collection came (System.nanoTime). */
    private static long firstWaiting;

    private FileRelease() {}

    private static ScheduledThreadPoolExecutor later() {
        ScheduledThreadPoolExecutor later = new ScheduledThreadPoolExecutor(1, app.unichat.support.Threads.daemon("media-file-release"));
        later.setRemoveOnCancelPolicy(true);
        return later;
    }

    /**
     * A player was disposed: the collection comes {@link #QUIET} after the last one, and no later than {@link #AT_MOST}
     * after the first one still waiting. Any thread.
     */
    static synchronized void disposed() {
        long now = System.nanoTime();
        if (pending == null || pending.isDone()) firstWaiting = now;
        else pending.cancel(false);
        schedule(now);
    }

    /** The collection waits {@code wait}, and a dispose {@code most} at most, from now on, a pending one too (tests). */
    static synchronized void waiting(Duration wait, Duration most) {
        quiet = wait;
        atMost = most;
        if (pending != null && pending.cancel(false)) schedule(System.nanoTime());
    }

    private static void schedule(long now) {
        long left = Math.max(0, atMost.toNanos() - (now - firstWaiting));
        pending = LATER.schedule(FileRelease::collect, Math.min(quiet.toNanos(), left), TimeUnit.NANOSECONDS);
    }

    /** How many collections were made (tests). */
    static int collections() { return COLLECTIONS.get(); }

    /** How many collections are waiting to be made (tests: one at most). */
    static int waitingCollections() { return LATER.getQueue().size(); }

    /** What's due on its thread done: a collection waiting no time is due at once (tests). */
    static void settled() throws InterruptedException, java.util.concurrent.ExecutionException {
        var _ = LATER.schedule(() -> { }, 0, TimeUnit.NANOSECONDS).get(); // the test waits for what was due (JUnit's limit)
    }

    @SuppressFBWarnings(value = "DM_GC", justification = "the only way to have JavaFX's reader of a disposed player's file closed on Windows (as its NOPMD says)")
    private static void collect() {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, JavaFX leaves a disposed player's reader to be collected; Windows keeps its file open till then
        COLLECTIONS.incrementAndGet();
    }
}
