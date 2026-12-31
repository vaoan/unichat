package app.unichat.ui.media;

import app.unichat.support.Later;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Has the files of disposed players closed on Windows: JavaFX leaves its reader of a player's file to be collected,
 * never closes it, and Windows keeps the file open till then (CI's runner: 40 of 40 still held three seconds on, all
 * released by a collection then and there), so the person's files couldn't be deleted or replaced. One collection
 * once players stop being disposed for {@link #QUIET}, {@link #AT_MOST} after the first at the latest: scrolling past clip
 * after clip costs one, not one each (the window's G1 collects concurrently when asked,
 * {@code -XX:+ExplicitGCInvokesConcurrent}, package.ps1). When is the core's clock's ({@link Later}); the collection is
 * made on a thread of its own, the clock's other jobs not waiting for it.
 */
final class FileRelease {
    /** How long after the last dispose the collection comes. */
    static final Duration QUIET = Duration.ofSeconds(2);
    /** The longest a dispose waits for its collection, however many come after it (a long fast scroll). */
    static final Duration AT_MOST = Duration.ofSeconds(10);

    private static final ExecutorService COLLECTING = Executors.newSingleThreadExecutor(app.unichat.support.Threads.daemon("media-file-release"));
    private static final AtomicInteger COLLECTIONS = new AtomicInteger();
    private static Later later = Later.REAL;
    /** What cancels the collection {@link #QUIET} after the last dispose, and the one {@link #AT_MOST} after the first. */
    private static @Nullable Runnable afterQuiet;
    private static @Nullable Runnable atMost;

    private FileRelease() {}

    /** A player was disposed: the collection comes {@link #QUIET} after the last one, {@link #AT_MOST} after the first at the latest. Any thread. */
    static synchronized void disposed() {
        if (afterQuiet != null) afterQuiet.run();
        afterQuiet = later.after(QUIET.toMillis(), FileRelease::due);
        if (atMost == null) atMost = later.after(AT_MOST.toMillis(), FileRelease::due);
    }

    /** Whatever is waiting is collected now, not at its time. */
    static void dueNow() {
        boolean waiting;
        synchronized (FileRelease.class) {
            waiting = afterQuiet != null;
        }
        if (waiting) due();
    }

    private static void due() {
        synchronized (FileRelease.class) {
            if (afterQuiet == null) return; // the other of the two came first
            cancelWaiting();
        }
        COLLECTING.execute(FileRelease::collect);
    }

    /** Collections are timed by {@code clock} from now on, none waiting (tests; {@link Later#REAL} back). */
    static synchronized void timingWith(Later clock) {
        cancelWaiting();
        later = clock;
    }

    /** Neither waiting collection comes. Its lock held. */
    private static void cancelWaiting() {
        if (afterQuiet != null) afterQuiet.run();
        if (atMost != null) atMost.run();
        afterQuiet = null;
        atMost = null;
    }

    /** How many collections were made (tests). */
    static int collections() { return COLLECTIONS.get(); }

    /** Every collection due made (tests). */
    static void settled() throws InterruptedException, ExecutionException {
        var _ = COLLECTING.submit(() -> { }).get(); // the test waits for what was due (JUnit's limit)
    }

    @SuppressFBWarnings(value = "DM_GC", justification = "the only way to have JavaFX's reader of a disposed player's file closed on Windows (as its NOPMD says)")
    private static void collect() {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, JavaFX leaves a disposed player's reader to be collected; Windows keeps its file open till then
        COLLECTIONS.incrementAndGet();
    }
}
