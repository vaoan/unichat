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

    /** Where the collection waits: one cancelled leaves it (one waiting, whatever was cancelled before it). */
    static final ScheduledThreadPoolExecutor LATER = later();
    private static final AtomicInteger COLLECTIONS = new AtomicInteger();
    private static volatile Duration quiet = QUIET;
    private static @Nullable ScheduledFuture<?> pending;

    private FileRelease() {}

    private static ScheduledThreadPoolExecutor later() {
        ScheduledThreadPoolExecutor later = new ScheduledThreadPoolExecutor(1, app.unichat.support.Threads.daemon("media-file-release"));
        later.setRemoveOnCancelPolicy(true);
        return later;
    }

    /** A player was disposed: the collection comes {@link #QUIET} after the last one. Any thread. */
    static synchronized void disposed() {
        if (pending != null) pending.cancel(false);
        pending = LATER.schedule(FileRelease::collect, quiet.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** The collection waits {@code wait} from now on, a pending one too, from now (tests). */
    static synchronized void waiting(Duration wait) {
        quiet = wait;
        if (pending != null && pending.cancel(false)) pending = LATER.schedule(FileRelease::collect, wait.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** How many collections were made (tests). */
    static int collections() { return COLLECTIONS.get(); }

    @SuppressFBWarnings(value = "DM_GC", justification = "the only way to have JavaFX's reader of a disposed player's file closed on Windows (as its NOPMD says)")
    private static void collect() {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, JavaFX leaves a disposed player's reader to be collected; Windows keeps its file open till then
        COLLECTIONS.incrementAndGet();
    }
}
