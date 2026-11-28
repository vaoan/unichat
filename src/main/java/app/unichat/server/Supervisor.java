package app.unichat.server;

import app.unichat.support.PathParts;
import app.unichat.support.Storage;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Runs the server's processes (tuwunel, one per bridge) and restarts any that exits on its own, waiting a bit
 * longer after each crash (up to {@code maxBackoff}). Output goes to each process's log file, redacted.
 *
 * <p>A process is never killed while it can still end by itself: stopping, restarting or pausing one asks it to end
 * (SIGTERM) and kills it only once its grace is up ({@link #GRACE}, or the one {@link #stopsLast} gave it). tuwunel
 * killed after the disk filled lost writes it had already answered and left a room's state broken (tuwunel issue 649).
 */
public final class Supervisor {
    /** How long a process has to end once asked, unless {@link #stopsLast} gave it another. */
    static final Duration GRACE = Duration.ofSeconds(5);
    /** After a kill, how long stopping waits for its exit before going on without it. */
    static final Duration AFTER_KILL = Duration.ofSeconds(2);
    /** How long stopping waits, once a process ended, for the last of its output to reach its log. */
    static final Duration DRAIN = Duration.ofSeconds(2);

    /** When a wait is up: in real time in the app, when the test says so in tests. */
    @FunctionalInterface
    interface Deadlines {
        CompletableFuture<?> after(Duration wait);
    }

    private static CompletableFuture<?> inRealTime(Duration wait) {
        return CompletableFuture.runAsync(() -> { }, CompletableFuture.delayedExecutor(wait.toMillis(), TimeUnit.MILLISECONDS));
    }

    private final Duration firstBackoff;
    private final Duration maxBackoff;
    private static final long STABLE_MS = 60_000;
    private final Map<String, Service> services = new ConcurrentHashMap<>();
    /** Processes the others depend on (the homeserver): stopped after all the others, each with its grace. */
    private final Map<String, Duration> last = new ConcurrentHashMap<>();
    private final Deadlines deadlines;

    /** Where each running process is noted as {@code <name>.pid} ("pid startMillis"), or null. */
    private final @Nullable Path runDir;
    /** Told of a process whose output says a write didn't fit ({@link Storage#writeFailed}). */
    private final Storage storage;

    public Supervisor(Path runDir) {
        this(Duration.ofSeconds(1), Duration.ofSeconds(30), runDir, Storage.SHARED);
    }

    Supervisor(Duration firstBackoff, Duration maxBackoff) {
        this(firstBackoff, maxBackoff, null, Storage.SHARED);
    }

    Supervisor(Duration firstBackoff, Duration maxBackoff, @Nullable Path runDir, Storage storage) {
        this(firstBackoff, maxBackoff, runDir, storage, Supervisor::inRealTime);
    }

    Supervisor(Duration firstBackoff, Duration maxBackoff, @Nullable Path runDir, Storage storage, Deadlines deadlines) {
        this.deadlines = deadlines;
        this.firstBackoff = firstBackoff;
        this.maxBackoff = maxBackoff;
        this.runDir = runDir;
        this.storage = storage;
    }

    /** {@code name} is stopped after every other process, and given {@code grace} to end before it's killed. */
    public void stopsLast(String name, Duration grace) {
        last.put(name, grace);
    }

    /** The longest {@link #stopAll} can take when the last ones stopped have {@code lastGrace}: the others' turn, then theirs. */
    public static Duration longestStop(Duration lastGrace) {
        return GRACE.plus(AFTER_KILL).plus(DRAIN).plus(lastGrace).plus(AFTER_KILL).plus(DRAIN);
    }

    private Duration grace(String name) {
        return last.getOrDefault(name, GRACE);
    }

    /**
     * Stops processes a previous Unichat left running (it was killed or crashed before stopping them), so they
     * don't hold the port or the database. Only a process whose pid AND start time match its note is touched, and it's
     * given its grace as at any stop (a homeserver still ending from the last run finishes).
     */
    public void reapOrphans() {
        if (runDir == null || !Files.isDirectory(runDir)) return;
        try (var files = Files.list(runDir)) {
            for (Path f : files.filter(x -> PathParts.name(x).endsWith(".pid")).toList()) {
                String[] parts = Files.readString(f).strip().split("\\s+");
                Files.deleteIfExists(f);
                if (parts.length != 2) continue;
                long pid = Long.parseLong(parts[0]);
                long started = Long.parseLong(parts[1]);
                Duration grace = grace(PathParts.name(f).replaceFirst("\\.pid$", ""));
                ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                        .filter(h -> h.info().startInstant().map(i -> i.toEpochMilli() == started).orElse(false))
                        .ifPresent(h -> {
                            h.destroy(); // lesson-ok: process-destroy-closes-output, a handle of a process not ours: no output to keep
                            try {
                                h.onExit().get(grace.toMillis(), TimeUnit.MILLISECONDS);
                            } catch (Exception e) {
                                h.destroyForcibly();
                            }
                        });
            }
        } catch (IOException | NumberFormatException e) {
            System.err.println("Could not check leftover processes: " + e);
        }
    }

    private void notePid(String name, Process p) {
        if (runDir == null) return;
        try {
            Files.createDirectories(runDir);
            long started = p.info().startInstant().map(java.time.Instant::toEpochMilli).orElse(0L);
            Files.writeString(runDir.resolve(name + ".pid"), p.pid() + " " + started);
        } catch (IOException e) {
            System.err.println("Could not note pid of " + name + ": " + e);
        }
    }

    private void forgetPid(String name) {
        if (runDir == null) return;
        try {
            Files.deleteIfExists(runDir.resolve(name + ".pid"));
        } catch (IOException ignored) {
            // Removed on the next start anyway.
        }
    }

    /** What happens to the processes, as it happens: lets tests wait for an event instead of polling. */
    interface Listener {
        /**
         * A line of {@code name}'s output was handed to its log. Only an urgent one (warn, error, fatal, or not JSON) is
         * on disk by now; the others wait in the buffer for the next flush.
         */
        default void logged(String name) { /* nothing by default */ }
        /** {@code name}'s process ended; {@code restarting} says whether a restart was scheduled for it. */
        default void exited(String name, boolean restarting) { /* nothing by default */ }
        /** {@code name} was started again after an exit. */
        default void restarted(String name) { /* nothing by default */ }
        /** {@code name} was asked to end, and the wait before its kill has begun. */
        default void ending(String name) { /* nothing by default */ }
    }

    private volatile Listener listener = new Listener() { };

    void listen(Listener l) { listener = l; }

    private final class Service {
        final String name;
        final Path workDir;
        final List<String> command;
        final Path log;
        final Map<String, String> env;
        volatile @Nullable Process process;
        /** Whether it's started again when it exits; changed, and read at its exit, holding the service. */
        boolean wanted = true;
        /** Its process ended and nothing will start it again (it was stopped or paused): a {@link #restart} must. */
        boolean idle;
        /** The process last asked to end, so it's asked once. */
        @Nullable Process asked;
        /** Done once its process's exit is handled, and once its output is all in the log. */
        volatile CompletableFuture<Void> handled = CompletableFuture.completedFuture(null);
        volatile CompletableFuture<Void> drained = CompletableFuture.completedFuture(null);
        final AtomicInteger restarts = new AtomicInteger();
        /** Crashes in a row without a stable run in between; sets the wait before the next restart. */
        final AtomicInteger streak = new AtomicInteger();
        volatile long launchedAt;

        Service(String name, Path workDir, List<String> command, Path log, Map<String, String> env) {
            this.name = name;
            this.workDir = workDir;
            this.command = command;
            this.log = log;
            this.env = env;
        }

        @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the server or a bridge from our install folder with fixed arguments, as a list, no shell")
        void launch() throws IOException {
            Files.createDirectories(PathParts.parent(log));
            ProcessBuilder builder = new ProcessBuilder(command).directory(workDir.toFile()).redirectErrorStream(true);
            builder.environment().putAll(env);
            Process p = builder.start();
            CompletableFuture<Void> copied = new CompletableFuture<>();
            synchronized (this) {
                process = p;
                idle = false;
                drained = copied;
            }
            launchedAt = System.currentTimeMillis();
            notePid(name, p);
            // Seen before it's written: with the disk full, writing it fails too.
            Thread pump = new Thread(() -> {
                try {
                    pump(p, log, line -> {
                        if (Storage.writeFailed(line)) storage.failed(name);
                    }, () -> listener.logged(name));
                } finally {
                    copied.complete(null);
                }
            }, "log-" + name);
            pump.setDaemon(true);
            pump.start();
            CompletableFuture<Void> exit = p.onExit().thenRun(() -> onExit(this, p));
            synchronized (this) {
                if (process == p) handled = exit;
            }
        }
    }

    /** Copies a process's output to its log, see {@link LogPump}. */
    static void pump(Process p, Path log) {
        LogPump.run(p, log, line -> { }, () -> { });
    }

    /** {@link LogPump#run}: {@code read} gets each line as it came, {@code afterLine} runs once it is written. */
    static void pump(Process p, Path log, java.util.function.Consumer<String> read, Runnable afterLine) {
        LogPump.run(p, log, read, afterLine);
    }

    /** Starts {@code name} (replacing a previous one with that name). */
    public void start(String name, Path workDir, List<String> command, Path log) throws IOException {
        start(name, workDir, command, log, Map.of());
    }

    /** As {@link #start(String, Path, List, Path)}, with {@code env} added to the process's environment (kept over restarts). */
    public synchronized void start(String name, Path workDir, List<String> command, Path log, Map<String, String> env) throws IOException {
        stop(name);
        Service s = new Service(name, workDir, command, log, Map.copyOf(env));
        services.put(name, s);
        s.launch();
    }

    private void onExit(Service s, Process p) {
        boolean again;
        synchronized (s) {
            again = s.wanted && s.process == p && services.get(s.name) == s;
            if (s.process == p) s.idle = !again;
        }
        if (!again) {
            listener.exited(s.name, false);
            return;
        }
        // A process that ran fine for a while starts over with short waits (days-old crashes don't count).
        if (System.currentTimeMillis() - s.launchedAt > STABLE_MS) s.streak.set(0);
        scheduleRestart(s);
        listener.exited(s.name, true);
    }

    private void scheduleRestart(Service s) {
        long delay = Math.min(maxBackoff.toMillis(), firstBackoff.toMillis() << Math.min(s.streak.get(), 10));
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(delay);
                synchronized (s) {
                    if (!s.wanted || services.get(s.name) != s) {
                        s.idle = true; // paused while it waited: a restart starts it
                        return;
                    }
                }
                s.restarts.incrementAndGet();
                s.streak.incrementAndGet();
                s.launch();
                listener.restarted(s.name);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                // Not launched, so no exit will come to retry it (full disk, binary being replaced): try again later.
                System.err.println("Could not restart " + s.name + ": " + e);
                scheduleRestart(s);
            }
        }, "restart-" + s.name);
        t.setDaemon(true);
        t.start();
    }

    public boolean isRunning(String name) {
        Service s = services.get(name);
        return s != null && s.process != null && s.process.isAlive();
    }

    public int restarts(String name) {
        Service s = services.get(name);
        return s == null ? 0 : s.restarts.get();
    }

    /**
     * Starts {@code name} over (it's hung or broken): asked to end, killed only once its grace is up, then started again
     * as after a crash. One {@link #pause}d starts now.
     */
    public void restart(String name) {
        Service s = services.get(name);
        if (s == null) return;
        boolean launchNow;
        synchronized (s) {
            s.wanted = true;
            // Ended while paused: nobody else will start it. Otherwise its exit (now or to come) does.
            launchNow = s.idle;
            s.idle = false;
        }
        if (!launchNow) {
            askToEnd(s);
            return;
        }
        try {
            s.launch();
            listener.restarted(name);
        } catch (IOException e) {
            System.err.println("Could not restart " + name + ": " + e);
            scheduleRestart(s);
        }
    }

    /** Ends {@code name} as a stop does, without waiting, and keeps it stopped until {@link #restart}. */
    public void pause(String name) {
        Service s = services.get(name);
        if (s == null) return;
        synchronized (s) {
            s.wanted = false;
        }
        askToEnd(s);
    }

    /**
     * Asks {@code s}'s process to end (SIGTERM) and kills it, with what it started, if it's still there once its grace is
     * up. Through its handle: {@code Process.destroy} also closes the process's output, so what it said while ending
     * was lost (tuwunel's "Received SIGTERM" never reached its log) and a Go bridge writing to it dies of SIGPIPE.
     */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "Process.destroyForcibly kills the process; the Process it returns is the same one")
    private void askToEnd(Service s) {
        Process p;
        synchronized (s) {
            p = s.process;
            if (p == null || !p.isAlive() || s.asked == p) return;
            s.asked = p;
        }
        p.toHandle().destroy();
        var _ = deadlines.after(grace(s.name)).thenRun(() -> {
            if (!p.isAlive()) return;
            System.err.println("Supervisor: " + s.name + " didn't end within " + grace(s.name).toSeconds() + " s; killing it");
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        });
        listener.ending(s.name);
    }

    /** Asks the process to end and returns once it did, and its output is in its log; killed once its grace is up. */
    public void stop(String name) {
        Service s = services.get(name);
        if (s == null) return;
        synchronized (s) {
            s.wanted = false;
        }
        askToEnd(s);
        Process p = s.process;
        try {
            if (p != null) {
                s.handled.get(grace(name).plus(AFTER_KILL).toMillis(), TimeUnit.MILLISECONDS);
                s.drained.get(DRAIN.toMillis(), TimeUnit.MILLISECONDS);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        } catch (ExecutionException | TimeoutException e) {
            System.err.println("Stopping " + name + ": " + e.getClass().getSimpleName());
        }
        // Only once it's gone: a Unichat that dies meanwhile leaves the note, and the next one gives it its grace.
        if (services.remove(name, s) && (p == null || !p.isAlive())) forgetPid(name);
    }

    /**
     * Stops everything: the processes that depend on others (the bridges) together, then the ones {@link #stopsLast} named
     * (the homeserver), so none is cut off mid-write by the others' waits. At most {@link #longestStop}.
     */
    public void stopAll() {
        List<String> first = services.keySet().stream().filter(n -> !last.containsKey(n)).toList();
        try (ExecutorService together = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String name : first) {
                var _ = together.submit(() -> stop(name));
            }
        }
        for (String name : List.copyOf(services.keySet())) stop(name);
    }
}
