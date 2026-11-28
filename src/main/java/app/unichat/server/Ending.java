package app.unichat.server;

import app.unichat.support.Os;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * Ending a process without losing what it writes: it's asked (SIGTERM) and killed only once its grace is up, and the
 * processes it started are ended too. Through handles: {@code Process.destroy} and {@code destroyForcibly} also close
 * the process's output, so what it said while ending was lost (tuwunel's "Received SIGTERM" never reached its log in
 * 218 starts) and a Go bridge writing then dies of SIGPIPE.
 */
final class Ending {
    /** After a kill, how long its exit may take before a wait goes on without it. */
    static final Duration AFTER_KILL = Duration.ofSeconds(2);

    private final Deadlines deadlines;

    Ending(Deadlines deadlines) {
        this.deadlines = deadlines;
    }

    /**
     * Asks {@code p} to end and kills it once {@code grace} is up if it's still there. The processes it had started (seen
     * before asking: once it's gone they're nobody's) are ended once it is, or killed with it. Done when they're gone.
     */
    CompletableFuture<Void> ask(String name, Process p, Duration grace) {
        List<ProcessHandle> children = p.descendants().toList();
        // Windows has no asking: ending is TerminateProcess, so the children go first, while they're still known (as the old kill did).
        if (Os.windows()) children.forEach(ProcessHandle::destroy);
        p.toHandle().destroy();
        var _ = deadlines.after(grace).thenRun(() -> {
            if (!p.isAlive()) return;
            System.err.println("Supervisor: " + name + " didn't end within " + grace.toSeconds() + " s; killing it");
            children.forEach(ProcessHandle::destroyForcibly);
            p.toHandle().destroyForcibly();
        });
        return p.onExit().thenCompose(x -> leftovers(children));
    }

    /** The children still alive after their parent: asked, then killed after {@link #AFTER_KILL}. Done when they're gone. */
    private CompletableFuture<Void> leftovers(List<ProcessHandle> children) {
        List<ProcessHandle> alive = children.stream().filter(ProcessHandle::isAlive).toList();
        if (alive.isEmpty()) return CompletableFuture.completedFuture(null);
        alive.forEach(ProcessHandle::destroy);
        var _ = deadlines.after(AFTER_KILL).thenRun(() -> alive.forEach(ProcessHandle::destroyForcibly));
        return CompletableFuture.allOf(alive.stream().map(ProcessHandle::onExit).toArray(CompletableFuture[]::new));
    }

    /**
     * A process a previous Unichat left running: asked, given its grace, then killed and given {@link #AFTER_KILL}.
     * Blocking; true once it's gone.
     */
    boolean reap(ProcessHandle h, Duration grace) throws InterruptedException {
        h.destroy(); // lesson-ok: process-destroy-closes-output, a handle: a leftover process has no output of ours
        if (deadlines.waitFor(h.onExit(), grace)) return true;
        h.destroyForcibly(); // lesson-ok: process-destroy-closes-output, a handle, as above
        return deadlines.waitFor(h.onExit(), AFTER_KILL);
    }
}
