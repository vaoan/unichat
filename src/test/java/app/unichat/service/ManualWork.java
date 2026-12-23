package app.unichat.service;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.Executor;

/** The core's blocking work, run when the test says: one task at a time, in the order given. */
public final class ManualWork implements Executor {
    private final Deque<Runnable> queued = new ArrayDeque<>();

    @Override
    public synchronized void execute(Runnable r) {
        queued.add(r);
    }

    /** How many tasks wait. */
    public synchronized int pending() { return queued.size(); }

    /** Runs the oldest task waiting; false when none waits. */
    public boolean runNext() {
        Runnable next;
        synchronized (this) {
            next = queued.poll();
        }
        if (next == null) return false;
        next.run();
        return true;
    }

    /** Runs tasks, those they give too, until none waits. */
    public void runAll() {
        boolean ran = true;
        while (ran) ran = runNext(); // each may queue more
    }
}
