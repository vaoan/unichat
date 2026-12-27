package app.unichat.update;

import app.unichat.settings.Settings;
import app.unichat.support.Seen;
import app.unichat.support.Threads;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;

/**
 * When a check asks GitHub (Unichat's own and the bridges'): a little after start, then whenever a day has passed since
 * the last one kept in {@code lastKey}, on its own worker, only with "Check for updates" on. While nobody can see
 * Unichat ({@link Seen}) the hourly looks don't ask; seen again, one look runs at once (missed ones count as one).
 */
final class DailyLook {
    private static final Duration FIRST_LOOK = Duration.ofSeconds(20);
    /** How often the worker looks whether a day has passed: a sleeping computer doesn't count awake time. */
    private static final Duration LOOK_EVERY = Duration.ofHours(1);

    private final ScheduledExecutorService worker;
    private final LongSupplier clock;
    private final String lastKey;
    private final Runnable check;
    private final Runnable everyLook;
    /** Set under the lock in start(); read on the worker. */
    private volatile boolean started;

    /** {@code check} runs on the worker when a look finds it due; it stamps the time itself ({@link #stamp}). */
    DailyLook(String thread, LongSupplier clock, String lastKey, Runnable check) {
        this(thread, clock, lastKey, check, () -> { });
    }

    /** {@code everyLook} runs after each look, due or not, and when the looks start. */
    DailyLook(String thread, LongSupplier clock, String lastKey, Runnable check, Runnable everyLook) {
        this.worker = Threads.oneTimer(thread);
        this.clock = clock;
        this.lastKey = lastKey;
        this.check = check;
        this.everyLook = everyLook;
    }

    /** Starts the looks (the real app only): {@link #begin}, then one a little after start and every hour. Again: nothing. */
    synchronized void start() {
        if (begin() == null) return;
        var _ = worker.scheduleWithFixedDelay(() -> { var _ = tick(); }, FIRST_LOOK.toSeconds(), LOOK_EVERY.toSeconds(), TimeUnit.SECONDS);
    }

    /**
     * Started, without the hourly looks (tests tick by hand): what's told is worked out now, a setting turned on looks at
     * once, and being seen again looks. Its listener of {@link Seen} (a test takes it away), or null when it had begun already.
     */
    synchronized @Nullable Consumer<Boolean> begin() {
        if (started) return null;
        started = true;
        worker.execute(everyLook);
        return listenToSeen();
    }

    boolean started() { return started; }

    /** Seen again: looks at once whether a check is due. */
    Consumer<Boolean> listenToSeen() {
        // Called under Seen's lock: only hands over to the worker.
        Consumer<Boolean> l = seen -> { if (seen) worker.execute(this::checkIfDue); };
        Seen.get().addListener(l);
        return l;
    }

    /** One look (the scheduled one too), on the worker; the future completes when it's done. */
    CompletableFuture<Void> tick() { return CompletableFuture.runAsync(this::checkIfDue, worker); }

    /** Completes when everything queued on the worker so far is done (tests wait on it, never on time). */
    CompletableFuture<Void> idle() { return CompletableFuture.runAsync(() -> { }, worker); }

    /** {@code r} on the worker, after what's queued. */
    void execute(Runnable r) { worker.execute(r); }

    /** {@code s}'s answer, worked out on the worker. */
    <T> CompletableFuture<T> supply(java.util.function.Supplier<T> s) { return CompletableFuture.supplyAsync(s, worker); }

    /** Runs the check if it's due: seen, checks on, and a day since the last stamp. On the worker. */
    void checkIfDue() {
        if (Seen.get().now() && Settings.get().checkUpdates() && UpdatePolicy.due(last(), clock.getAsLong())) check.run();
        everyLook.run();
    }

    /** The check asked now: the next is due a day from now. */
    void stamp() { Settings.get().set(lastKey, Long.toString(clock.getAsLong())); }

    private long last() {
        try {
            return Long.parseLong(Settings.get().getString(lastKey, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
