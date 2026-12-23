package app.unichat.support;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** The core's timers run by the test's hand: time moves only when it says, so no test waits on the clock. */
public final class ManualLater implements Later {
    private record Job(long at, long order, Runnable r) {}

    private final List<Job> jobs = new ArrayList<>();
    private long now;
    private long made;

    @Override
    public synchronized Runnable after(long ms, Runnable r) {
        Job j = new Job(now + ms, made++, r);
        jobs.add(j);
        return () -> {
            synchronized (this) {
                jobs.remove(j);
            }
        };
    }

    /** Moves time on by {@code elapsedMs} and runs every job whose time has come, in the order they fall due. */
    public void runDue(long elapsedMs) {
        long until;
        synchronized (this) {
            now += elapsedMs;
            until = now;
        }
        runUntil(until);
    }

    /** Runs every job waiting, and the ones they ask for in turn, whatever their time. */
    public void runAll() {
        runUntil(Long.MAX_VALUE);
    }

    /** How many jobs wait. */
    public synchronized int pending() {
        return jobs.size();
    }

    private void runUntil(long until) {
        while (true) {
            Job next;
            synchronized (this) {
                next = jobs.stream().filter(j -> j.at() <= until).min(Comparator.comparingLong(Job::at).thenComparingLong(Job::order)).orElse(null);
                if (next == null) return;
                jobs.remove(next);
                if (next.at() > now) now = next.at();
            }
            next.r().run();
        }
    }
}
