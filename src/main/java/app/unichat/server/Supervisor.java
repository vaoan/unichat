package app.unichat.server;

import app.unichat.support.PathParts;
import app.unichat.support.Storage;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Runs the server's processes (tuwunel, one per bridge) and restarts any that exits on its own, waiting a bit
 * longer after each crash (up to {@code maxBackoff}). Output goes to each process's log file, redacted.
 *
 * <p>A process is never killed while it can still end by itself: stopping, restarting or pausing one asks it to end
 * (SIGTERM) and kills it only once its grace is up ({@link #GRACE}, or the one {@link #grace(String, Duration)} gave it;
 * {@link Ending}). tuwunel killed after the disk filled lost writes it had already answered and left a room's state broken
 * (tuwunel issue 649).
 */
public final class Supervisor {
    /** How long a process has to end once asked, unless {@link #grace(String, Duration)} gave it another. */
    static final Duration GRACE = Duration.ofSeconds(5);
    static final Duration AFTER_KILL = Ending.AFTER_KILL;
    /** How long a stop waits for a process's children once it's gone: a little past their kill, so the wait never ends first. */
    static final Duration CHILDREN_WAIT = AFTER_KILL.plusSeconds(1);
    /** How long stopping waits, once a process ended, for the last of its output to reach its log. */
    static final Duration DRAIN = Duration.ofSeconds(2);

    private final Duration firstBackoff;
    private final Duration maxBackoff;
    private static final long STABLE_MS = 60_000;
    private final Map<String, Service> services = new ConcurrentHashMap<>();
    /** Each process's grace, when not {@link #GRACE}. */
    private final Map<String, Duration> graces = new ConcurrentHashMap<>();
    /** Processes the others depend on (the homeserver): stopped and paused after all the others. */
    private final Set<String> last = ConcurrentHashMap.newKeySet();
    private final Deadlines deadlines;
    private final Ending ending;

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
        this(firstBackoff, maxBackoff, runDir, storage, Deadlines::inRealTime);
    }

    Supervisor(Duration firstBackoff, Duration maxBackoff, @Nullable Path runDir, Storage storage, Deadlines deadlines) {
        this.deadlines = deadlines;
        this.ending = new Ending(deadlines);
        this.firstBackoff = firstBackoff;
        this.maxBackoff = maxBackoff;
        this.runDir = runDir;
        this.storage = storage;
    }

    /** {@code name} has {@code grace} to end once asked, before it's killed. */
    public void grace(String name, Duration grace) {
        graces.put(name, grace);
    }

    Duration graceOf(String name) {
        return graces.getOrDefault(name, GRACE);
    }

    /** {@code name} is stopped (and paused) after every other process: the others depend on it. */
    public void stopLast(String name) {
        last.add(name);
    }

    boolean stopsLast(String name) {
        return last.contains(name);
    }

    /**
     * The longest {@link #stopAll} can take when the ones stopped last have {@code lastGrace}: the others' turn (their
     * grace, a kill, their children, their output), then theirs.
     */
    public static Duration longestStop(Duration lastGrace) {
        Duration rest = AFTER_KILL.plus(CHILDREN_WAIT).plus(DRAIN);
        return GRACE.plus(rest).plus(lastGrace).plus(rest);
    }

    /**
     * Stops processes a previous Unichat left running (it was killed or crashed before stopping them), so they
     * don't hold the port or the database. Only a process whose pid AND start time match its note is touched, and it's
     * given its grace as at any stop (a homeserver still ending from the last run finishes). Its note goes once it's gone.
     */
    public void reapOrphans() {
        if (runDir == null || !Files.isDirectory(runDir)) return;
        try (var files = Files.list(runDir)) {
            for (Path f : files.filter(x -> PathParts.name(x).endsWith(".pid")).toList()) {
                String[] parts = Files.readString(f).strip().split("\\s+");
                Long pid = parts.length == 2 ? app.unichat.support.Numbers.longOf(parts[0]) : null;
                Long started = parts.length == 2 ? app.unichat.support.Numbers.longOf(parts[1]) : null;
                var orphan = pid == null || started == null ? java.util.Optional.<ProcessHandle>empty()
                        : ProcessHandle.of(pid).filter(ProcessHandle::isAlive)
                        .filter(h -> h.info().startInstant().map(i -> i.toEpochMilli() == started).orElse(false));
                String name = PathParts.name(f).replaceFirst("\\.pid$", "");
                if (orphan.isEmpty() || ending.reap(orphan.orElseThrow(), graceOf(name))) {
                    Files.deleteIfExists(f);
                } else {
                    System.err.println("A leftover " + name + " didn't end; its note stays for the next start");
                }
            }
        } catch (IOException e) {
            System.err.println("Could not check leftover processes: " + e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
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

    /** Deletes {@code name}'s note only when it's {@code p}'s: a Unichat started meanwhile noted its own. */
    private void forgetPid(String name, Process p) {
        if (runDir == null) return;
        Path note = runDir.resolve(name + ".pid");
        try {
            if (Files.exists(note) && Files.readString(note).strip().startsWith(p.pid() + " ")) Files.delete(note);
        } catch (IOException ignored) {
            // Checked again on the next start anyway.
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
        /** Everything below is changed holding the service; the volatile ones are also read without it. */
        volatile @Nullable Process process;
        /** Whether it's started again when it exits. */
        boolean wanted = true;
        /** Being stopped for good: nothing starts it again, whatever asks. */
        boolean stopping;
        /** Its process ended and nothing will start it again (it was paused): a {@link #restart} must. */
        boolean idle;
        /** A start came while it was being set up ({@link #settingUp}): it comes once the setup is done. */
        boolean deferred;
        /** The process last asked to end, and when it and its children are gone. */
        @Nullable Process asked;
        CompletableFuture<Void> gone = CompletableFuture.completedFuture(null);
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

        /**
         * Starts its process, unless it's being stopped, not wanted (then it's idle), replaced or already running; true when
         * it did. All of it holding the service, so a stop or pause can't come between the check and the start.
         */
        @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the server or a bridge from our install folder with fixed arguments, as a list, no shell")
        synchronized boolean launch() throws IOException {
            Process running = process;
            if (stopping || services.get(name) != this || (running != null && running.isAlive())) return false;
            if (!wanted) {
                idle = true;
                return false;
            }
            if (settingUp.contains(name)) {
                deferred = true; // its config is being written: it reads it once that's done
                return false;
            }
            Files.createDirectories(PathParts.parent(log));
            ProcessBuilder builder = new ProcessBuilder(command).directory(workDir.toFile()).redirectErrorStream(true);
            builder.environment().putAll(env);
            app.unichat.support.Processes.withoutJvmNotes(builder); // its log is read: a JVM's note about its options isn't the program's
            Process p = builder.start();
            CompletableFuture<Void> copied = new CompletableFuture<>();
            process = p;
            idle = false;
            drained = copied;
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
            // Handled on a thread of its own: inline (a process already gone) it could start the next one inside this
            // launch, whose handling this line would then overwrite with the old one's.
            handled = p.onExit().thenRunAsync(() -> onExit(this, p));
            return true;
        }
    }

    /** Copies a process's output to its log, see {@link LogPump}. */
    static void pump(Process p, Path log) {
        LogPump.run(p, log, line -> { }, () -> { });
    }

    /** {@link LogPump#run}: {@code read} gets each line as it came, {@code afterLine} runs once it is written. */
    static void pump(Process p, Path log, Consumer<String> read, Runnable afterLine) {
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
            again = s.wanted && !s.stopping && s.process == p && services.get(s.name) == s;
            if (s.process == p) s.idle = !again && !s.stopping;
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

    /** After its wait, it's started again, if it's still wanted then (checked holding it: {@link Service#launch}). */
    private void scheduleRestart(Service s) {
        Duration delay = app.unichat.support.Backoff.delay(firstBackoff, maxBackoff, s.streak.get() + 1);
        var _ = deadlines.after(delay).thenRun(() -> {
            try {
                if (!s.launch()) return;
                s.restarts.incrementAndGet();
                s.streak.incrementAndGet();
                listener.restarted(s.name);
            } catch (IOException e) {
                // Not launched, so no exit will come to retry it (full disk, binary being replaced): try again later.
                System.err.println("Could not restart " + s.name + ": " + e);
                scheduleRestart(s);
            }
        });
    }

    /** A setup's work: writing a bridge's config, running its setup commands. */
    @FunctionalInterface
    public interface Setup {
        void run() throws IOException, InterruptedException;
    }

    /** The names being set up now ({@link #settingUp}): nothing starts them. */
    private final Set<String> settingUp = ConcurrentHashMap.newKeySet();

    /**
     * {@code setup} with nothing starting {@code name} meanwhile: a restart due (its crash's wait, the watchdog's) waits
     * for its end, then comes at once. One running is left as it is: it read its config as it started. Whatever the setup
     * does, failed or not, the start it held back comes after.
     */
    public void settingUp(String name, Setup setup) throws IOException, InterruptedException {
        Object starting = startLock(name);
        // Marked holding the service, as launch() checks it: a start already underway ends first, none begins after.
        synchronized (starting) {
            settingUp.add(name);
        }
        try {
            setup.run();
        } finally {
            settingUp.remove(name);
            startDeferred(name);
        }
    }

    /** What a start of {@code name} holds ({@code Service.launch}); a lock of its own when it was never started. */
    Object startLock(String name) {
        Service s = services.get(name);
        return s != null ? s : settingUp;
    }

    private void startDeferred(String name) {
        Service s = services.get(name);
        if (s == null) return;
        boolean launched;
        try {
            synchronized (s) {
                if (!s.deferred) return;
                s.deferred = false;
                launched = s.launch();
            }
        } catch (IOException e) {
            System.err.println("Could not restart " + name + ": " + e);
            scheduleRestart(s);
            return;
        }
        if (launched) listener.restarted(name);
    }

    public boolean isRunning(String name) {
        Service s = services.get(name);
        Process p = s == null ? null : s.process;
        return p != null && p.isAlive();
    }

    public int restarts(String name) {
        Service s = services.get(name);
        return s == null ? 0 : s.restarts.get();
    }

    /**
     * Starts {@code name} over (it's hung or broken): asked to end, killed only once its grace is up, then started again
     * as after a crash. One {@link #pause}d starts now; one being stopped stays stopped.
     */
    public void restart(String name) {
        Service s = services.get(name);
        if (s == null) return;
        boolean launched;
        try {
            synchronized (s) {
                if (s.stopping) return;
                s.wanted = true;
                // Ended while paused: nobody else will start it. Otherwise its exit (now or to come) does.
                launched = s.idle && s.launch();
            }
        } catch (IOException e) {
            System.err.println("Could not restart " + name + ": " + e);
            scheduleRestart(s);
            return;
        }
        if (launched) {
            listener.restarted(name);
        } else {
            var _ = askToEnd(s); // its exit starts it over: nothing to wait for here
        }
    }

    /** Ends {@code name} as a stop does and keeps it stopped until {@link #restart}. Returns once it's gone. */
    public void pause(String name) {
        Service s = services.get(name);
        if (s == null) return;
        synchronized (s) {
            if (s.stopping) return;
            s.wanted = false;
        }
        awaitEnd(s);
    }

    /** {@link #pause} each of {@code names}: the others together, then the ones {@link #stopLast} named. */
    public void pauseAll(Collection<String> names) {
        inTurn(names, this::pause, true);
    }

    /** Asks {@code s}'s process to end, once ({@link Ending#ask}); done when it and its children are gone. */
    private CompletableFuture<Void> askToEnd(Service s) {
        Process p;
        CompletableFuture<Void> gone;
        synchronized (s) {
            p = s.process;
            if (p == null || !p.isAlive() || s.asked == p) return s.gone;
            s.asked = p;
            s.gone = ending.ask(s.name, p, graceOf(s.name));
            gone = s.gone;
        }
        listener.ending(s.name);
        return gone;
    }

    /** Asks and waits: its exit handled, its children gone, its output in the log, each at most its share of the time. */
    private void awaitEnd(Service s) {
        CompletableFuture<Void> gone = askToEnd(s);
        try {
            if (!deadlines.waitFor(s.handled, graceOf(s.name).plus(AFTER_KILL))) {
                System.err.println("Stopping " + s.name + ": it outlived its kill");
            }
            deadlines.waitFor(gone, CHILDREN_WAIT);
            deadlines.waitFor(s.drained, DRAIN);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** Asks the process to end and returns once it did, and its output is in its log; killed once its grace is up. */
    public void stop(String name) {
        Service s = services.get(name);
        if (s == null) return;
        synchronized (s) {
            s.stopping = true;
            s.wanted = false;
        }
        awaitEnd(s);
        Process p = s.process;
        services.remove(name, s);
        // Only once it's gone: a Unichat that dies meanwhile leaves the note, and the next one gives it its grace.
        if (p != null && !p.isAlive()) forgetPid(name, p);
    }

    /**
     * Stops everything: the processes that depend on others (the bridges) together, then the ones {@link #stopLast} named
     * (the homeserver), so none is cut off mid-write by the others' waits. At most {@link #longestStop}.
     */
    public void stopAll() {
        inTurn(List.copyOf(services.keySet()), this::stop, false);
    }

    /**
     * {@code each} of {@code names}: those not stopped last together, then the others one by one; with
     * {@code notLastIfInterrupted}, an interrupt during the first turn (the watchdog stopping) leaves the last ones as
     * they are, so they never go before the others.
     */
    private void inTurn(Collection<String> names, Consumer<String> each, boolean notLastIfInterrupted) {
        try (ExecutorService together = Executors.newVirtualThreadPerTaskExecutor()) {
            for (String name : names) {
                if (!last.contains(name)) {
                    var _ = together.submit(() -> each.accept(name));
                }
            }
        }
        if (notLastIfInterrupted && Thread.currentThread().isInterrupted()) return;
        for (String name : names) {
            if (last.contains(name)) each.accept(name);
        }
    }
}
