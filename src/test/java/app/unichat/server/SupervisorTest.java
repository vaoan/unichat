package app.unichat.server;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SupervisorTest {
    @TempDir Path dir;
    // No wait before a restart: the tests follow the Supervisor's events, not its timing.
    private static final Duration FIRST_BACKOFF = Duration.ZERO;
    private static final Duration MAX_BACKOFF = Duration.ZERO;

    private final app.unichat.service.Changes changes = new app.unichat.service.Changes();
    /**
     * Every wait the Supervisor asked for (graces, bounds, backoffs), in order, each with its end: up only when the test
     * says so, but one of zero (no backoff) is up at once. One list of both, added in one step: two lists filled one
     * after the other let the test read a wait whose end wasn't there yet (an index past the end, now and then).
     */
    private record Wait(Duration length, CompletableFuture<Void> up) {}
    private final List<Wait> waits = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Set when the test is done: whatever is still running is killed at once. */
    private volatile boolean over;
    private final Deadlines byHand = wait -> {
        CompletableFuture<Void> up = over || wait.isZero() ? CompletableFuture.completedFuture(null) : new CompletableFuture<>();
        waits.add(new Wait(wait, up));
        changes.changed();
        return up;
    };

    /** How long each wait asked for was, in order. */
    private List<Duration> graces() {
        return waits.stream().map(Wait::length).toList();
    }

    /** The end of the first wait of {@code length}. */
    private CompletableFuture<Void> upOf(Duration length) {
        return waits.stream().filter(w -> w.length().equals(length)).findFirst().orElseThrow().up();
    }

    private final Supervisor sup = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, null, app.unichat.support.Storage.SHARED, byHand);
    /** Others a test makes, stopped after it as {@code sup} is. */
    private final List<Supervisor> others = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Each exit the Supervisor handled: "name:true" when it scheduled a restart. */
    private final List<String> exits = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Whose lines were handed to their logs, who was started again and who was asked to end, in order. */
    private final List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> restarted = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> ending = new java.util.concurrent.CopyOnWriteArrayList<>();

    SupervisorTest() {
        heard(sup);
    }

    /** {@code s}, its events in this test's lists. */
    private Supervisor heard(Supervisor s) {
        s.listen(new Supervisor.Listener() {
            @Override public void logged(String name) {
                logged.add(name);
                changes.changed();
            }
            @Override public void exited(String name, boolean restarting) {
                exits.add(name + ":" + restarting);
                changes.changed();
            }
            @Override public void restarted(String name) {
                restarted.add(name);
                changes.changed();
            }
            @Override public void ending(String name) {
                ending.add(name);
                changes.changed();
            }
        });
        return s;
    }

    /** A supervisor of this test's that notes its processes in {@code run}. */
    private Supervisor noting(Path run, Duration firstBackoff) {
        Supervisor s = heard(new Supervisor(firstBackoff, firstBackoff, run, app.unichat.support.Storage.SHARED, byHand));
        others.add(s);
        return s;
    }

    @AfterEach
    void stop() {
        over = true;
        waits.forEach(w -> w.up().complete(null));
        sup.stopAll();
        others.forEach(Supervisor::stopAll);
    }

    /** The waits asked for and not up yet, but those of {@code kept}. */
    private void endWaitsBut(Duration kept) {
        for (Wait w : waits) if (!w.length().equals(kept)) w.up().complete(null);
    }

    private boolean pendingBut(Duration kept) {
        return waits.stream().anyMatch(w -> !w.length().equals(kept) && !w.up().isDone());
    }

    private static long pidIn(Path note) throws java.io.IOException {
        return app.unichat.Present.of(app.unichat.support.Numbers.longOf(Files.readString(note).strip().split(" ")[0]));
    }

    /**
     * A watchdog restart while quitting waited for a process could start a new one nobody supervised: the stop had made it
     * unwanted, the restart wanted again, its exit started it over, and the stop then forgot its note. A stop is for good.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void aRestartDuringAStopStartsNothing() throws Exception {
        Path run = dir.resolve("run");
        Supervisor s = noting(run, FIRST_BACKOFF);
        Path log = dir.resolve("x.log");
        s.start("x", dir, fake("stubborn"), log);
        await(() -> contains(log, "started"));
        CompletableFuture<Void> stopping = changes.whenDone(CompletableFuture.runAsync(() -> s.stop("x")));
        await(() -> ending.contains("x"));
        s.restart("x");
        upOf(Supervisor.GRACE).complete(null); // its grace is up: killed
        await(() -> stopping.isDone() || !restarted.isEmpty());
        assertEquals(List.of(), restarted);
        stopping.get();
        assertEquals(List.of("x:false"), exits, "no restart scheduled");
        assertEquals(List.of(), restarted);
        assertFalse(s.isRunning("x"));
        assertFalse(Files.exists(run.resolve("x.pid")), "gone, so its note too");
    }

    /** One that outlives its stop (even its kill) keeps its note: the next Unichat ends it before starting its own. */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void aProcessThatOutlivesItsStopKeepsItsNote() throws Exception {
        Path run = dir.resolve("run");
        Supervisor s = noting(run, FIRST_BACKOFF);
        Path log = dir.resolve("x.log");
        s.start("x", dir, fake("stubborn"), log);
        await(() -> contains(log, "started"));
        long pid = pidIn(run.resolve("x.pid"));
        CompletableFuture<Void> stopping = changes.whenDone(CompletableFuture.runAsync(() -> s.stop("x")));
        try {
            while (!stopping.isDone()) {
                await(() -> stopping.isDone() || pendingBut(Supervisor.GRACE));
                endWaitsBut(Supervisor.GRACE); // every wait of the stop is over, the kill never comes
            }
            stopping.get();
            assertTrue(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false));
            assertEquals(pid, pidIn(run.resolve("x.pid")));
        } finally {
            var left = ProcessHandle.of(pid);
            if (left.isPresent()) {
                left.orElseThrow().destroyForcibly();
                left.orElseThrow().onExit().get();
            }
        }
    }

    /** Quitting and opening Unichat again at once: the old run's stop mustn't delete the note the new run just wrote. */
    @Test
    void aStopForgetsOnlyItsOwnNote() throws Exception {
        Path run = dir.resolve("run");
        Supervisor old = noting(run, FIRST_BACKOFF);
        Supervisor next = noting(run, FIRST_BACKOFF);
        old.start("svc", dir, fake("run"), dir.resolve("old.log"));
        next.start("svc", dir, fake("run"), dir.resolve("next.log"));
        long nextPid = pidIn(run.resolve("svc.pid"));
        old.stop("svc");
        assertEquals(nextPid, pidIn(run.resolve("svc.pid")));
        next.stop("svc");
        assertFalse(Files.exists(run.resolve("svc.pid")));
    }

    /**
     * A homeserver the last run left behind got 5 s like any process, and its note went before it did: a leftover tuwunel
     * is asked with its own grace, killed only once that's up, and its note stays until it's gone.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this test JVM's own java and class path, as a list, no shell")
    void aLeftoverIsGivenItsGraceAndItsNoteGoesOnceItsGone() throws Exception {
        Path run = dir.resolve("run");
        // What the run before left: a homeserver still running, and its note.
        Process leftover = app.unichat.support.Processes.withoutJvmNotes(new ProcessBuilder(fake("stubborn")).redirectErrorStream(true)).start();
        try (java.io.BufferedReader said = new java.io.BufferedReader(new java.io.InputStreamReader(leftover.getInputStream(),
                java.nio.charset.StandardCharsets.UTF_8))) {
            assertEquals("started", said.readLine(), "from here on it answers being asked");
        }
        long pid = leftover.pid();
        Files.createDirectories(run);
        Files.writeString(run.resolve("homeserver.pid"), pid + " " + leftover.info().startInstant().orElseThrow().toEpochMilli());
        Duration grace = Duration.ofSeconds(30);
        Supervisor next = noting(run, FIRST_BACKOFF);
        next.grace("homeserver", grace);
        CompletableFuture<Void> reaping = changes.whenDone(CompletableFuture.runAsync(next::reapOrphans));
        await(() -> graces().contains(grace) || graces().contains(Supervisor.GRACE) || reaping.isDone());
        assertTrue(graces().contains(grace), "its own grace: " + graces());
        assertTrue(ProcessHandle.of(pid).map(ProcessHandle::isAlive).orElse(false), "asked, not killed");
        assertTrue(Files.exists(run.resolve("homeserver.pid")), "still there: its note stays");

        upOf(grace).complete(null);
        await(reaping::isDone);
        reaping.get();
        assertFalse(leftover.isAlive());
        assertFalse(Files.exists(run.resolve("homeserver.pid")));
    }

    /**
     * The watchdog stopping interrupts a round pausing the server: the bridges' turn is cut short, and the homeserver is
     * left as it is rather than stopped before them.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void anInterruptedPauseNeverStopsTheHomeserverFirst() throws Exception {
        sup.stopLast("homeserver");
        for (String name : List.of("homeserver", "telegram")) sup.start(name, dir, fake("polite"), dir.resolve(name + ".log"));
        for (String name : List.of("homeserver", "telegram")) await(() -> contains(dir.resolve(name + ".log"), "started"));
        Thread.currentThread().interrupt();
        try {
            sup.pauseAll(List.of("telegram", "homeserver"));
        } finally {
            assertTrue(Thread.interrupted(), "the interrupt is kept for whoever asked");
        }
        assertFalse(ending.contains("homeserver"), ending.toString());
        assertTrue(sup.isRunning("homeserver"));
    }

    /**
     * A process gone before its exit was watched had its exit handled inside the launch, which with no backoff started the
     * next one there, and the launch then set the old one's handling over the new one's. A crash loop with no wait: a stop
     * waits for the one running. (Whether a process is gone before its exit is watched is a race: this can't force it.)
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "sh")
    void aCrashLoopWithNoWaitKeepsEachExitItsOwn() throws Exception {
        sup.start("gone", dir, List.of("sh", "-c", "exit 3"), dir.resolve("gone.log"));
        await(() -> sup.restarts("gone") >= 20);
        sup.stop("gone");
        assertFalse(sup.isRunning("gone"), "the stop waited for the one running, not an older one's handling");
    }

    /** The disk went low while a crashed process waited to start again: paused, it stays stopped, and a restart starts it. */
    @Test
    void aPauseDuringACrashsWaitKeepsItStoppedUntilARestart() throws Exception {
        Duration backoff = Duration.ofMillis(1);
        Supervisor s = noting(dir.resolve("run"), backoff);
        s.start("crash", dir, fake("crash"), dir.resolve("crash.log"));
        await(() -> exits.contains("crash:true") && graces().contains(backoff));
        s.pause("crash");
        upOf(backoff).complete(null); // its wait is over: it isn't started, it's paused
        assertEquals(List.of(), restarted);
        assertFalse(s.isRunning("crash"));

        s.restart("crash");
        assertEquals(List.of("crash"), restarted, "started at once: nothing else would");
    }

    /**
     * Nothing starts a bridge while it's set up (its config written, {@code -g} run): its crash's restart or the
     * watchdog's would read config.yaml as the setup renamed a new one over it, which Windows refuses (2026-12-30, the
     * person's Windows PC: four bridges failed setup with exit 22). A restart due meanwhile comes once the setup is done.
     */
    @Test
    void nothingStartsAProcessWhileItsSetUp() throws Exception {
        Duration backoff = Duration.ofMillis(1);
        Supervisor s = noting(dir.resolve("run"), backoff);
        s.start("crash", dir, fake("crash"), dir.resolve("crash.log"));
        await(() -> exits.contains("crash:true") && graces().contains(backoff));
        s.settingUp("crash", () -> {
            upOf(backoff).complete(null); // its crash's wait is over meanwhile
            s.restart("crash"); // and the watchdog asks for it
            assertEquals(List.of(), restarted, "nothing started during its setup");
            assertFalse(s.isRunning("crash"));
        });
        assertEquals(List.of("crash"), restarted, "started once, as soon as its setup is done");
    }

    /** A start already underway when the setup begins (holding the service) ends before anything is written. */
    @Test
    void aSetupWaitsForAStartAlreadyUnderway() throws Exception {
        Duration backoff = Duration.ofMillis(1);
        Supervisor s = noting(dir.resolve("run"), backoff);
        s.start("crash", dir, fake("crash"), dir.resolve("crash.log"));
        await(() -> exits.contains("crash:true") && graces().contains(backoff));
        CompletableFuture<Void> setUp = new CompletableFuture<>();
        Thread setup;
        synchronized (s.startLock("crash")) { // a launch underway
            setup = Thread.ofPlatform().start(() -> {
                try {
                    s.settingUp("crash", () -> setUp.complete(null));
                } catch (Exception e) {
                    setUp.completeExceptionally(e);
                }
            });
            while (setup.getState() != Thread.State.BLOCKED && setup.isAlive()) Thread.onSpinWait();
            assertFalse(setUp.isDone(), "nothing written while a start is underway");
        }
        setUp.get();
        setup.join(); // lesson-ok: test-future-join, a Thread
        upOf(backoff).complete(null);
    }

    @Test
    void aSetupThatFailsStillLetsItStart() throws Exception {
        Duration backoff = Duration.ofMillis(1);
        Supervisor s = noting(dir.resolve("run"), backoff);
        s.start("crash", dir, fake("crash"), dir.resolve("crash.log"));
        await(() -> exits.contains("crash:true") && graces().contains(backoff));
        java.io.IOException failed = org.junit.jupiter.api.Assertions.assertThrows(java.io.IOException.class, () -> s.settingUp("crash", () -> {
            upOf(backoff).complete(null);
            throw new java.io.IOException("exit 22");
        }));
        assertEquals("exit 22", failed.getMessage());
        assertEquals(List.of("crash"), restarted, "its restart wasn't lost");
    }

    /**
     * A bridge's children (a converter it started) outlived it: they were ended only by a kill, and on Windows not at all
     * once their parent had gone. They're seen before asking, and ended once their parent is.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void whatAProcessStartedEndsWithIt() throws Exception {
        Path log = dir.resolve("parent.log");
        sup.start("parent", dir, fake("parent"), log);
        await(() -> contains(log, "started"));
        long child = Long.parseLong(Files.readString(log).lines().filter(l -> l.startsWith("child ")).findFirst().orElseThrow()
                .substring("child ".length()));
        sup.stop("parent");
        assertFalse(ProcessHandle.of(child).map(ProcessHandle::isAlive).orElse(false), "its child ended with it");
        assertTrue(graces().contains(Supervisor.CHILDREN_WAIT), graces().toString());
        assertTrue(Supervisor.CHILDREN_WAIT.compareTo(Ending.AFTER_KILL) > 0, "the wait outlasts their kill, never ends first");
    }

    /**
     * tuwunel's "Received SIGTERM" never reached its log in 218 starts: {@code Process.destroy} closes the process's output
     * as it asks it to end, so whatever it said while ending was lost (and a Go bridge writing to it dies of SIGPIPE).
     * Stopping keeps it open, and returns once the last of it is in the log.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void whatAProcessSaysWhileEndingReachesItsLog() throws Exception {
        Path log = dir.resolve("polite.log");
        sup.start("polite", dir, fake("polite"), log);
        await(() -> contains(log, "started"));
        sup.stop("polite");
        assertTrue(contains(log, "goodbye"), Files.readString(log));
        assertFalse(sup.isRunning("polite"));
    }

    /**
     * The watchdog killed tuwunel (SIGKILL) 21 times, 5 of them only because it was slow to answer, and a kill after the
     * disk filled lost writes it had already answered (tuwunel issue 649). A restart asks first, and kills only once
     * the grace is up.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void aRestartAsksTheProcessToEndAndKillsItOnlyOnceTheGraceIsUp() throws Exception {
        Path log = dir.resolve("stubborn.log");
        sup.start("stubborn", dir, fake("stubborn"), log);
        await(() -> contains(log, "started"));
        sup.restart("stubborn");
        await(() -> contains(log, "asked to end") || !exits.isEmpty());
        assertEquals(List.of(), exits, "asked, not killed: it's still busy");
        assertTrue(sup.isRunning("stubborn"));
        assertEquals(List.of(Supervisor.GRACE), graces(), "its grace, and no other wait");

        waits.getFirst().up().complete(null);
        await(() -> restarted.contains("stubborn") && !exits.isEmpty());
        assertEquals(List.of("stubborn:true"), exits, "killed once its grace was up, and started again");
    }

    /** One that ends when asked is never killed: it's started again as after a crash. */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void aRestartOfOneThatEndsWhenAskedNeedsNoKill() throws Exception {
        Path log = dir.resolve("polite.log");
        sup.start("polite", dir, fake("polite"), log);
        await(() -> contains(log, "started"));
        sup.restart("polite");
        await(() -> restarted.contains("polite"));
        assertEquals(List.of("polite"), ending);
        assertFalse(waits.getFirst().up().isDone(), "it ended by itself, inside its grace");
        await(() -> count(log, "started") >= 2);
    }

    /** The disk is nearly full: the server ends cleanly and stays stopped (no restart after its exit) until there's room. */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void aPausedProcessStaysStoppedUntilItsRestarted() throws Exception {
        Path log = dir.resolve("polite.log");
        sup.start("polite", dir, fake("polite"), log);
        await(() -> contains(log, "started"));
        sup.pause("polite");
        await(() -> !exits.isEmpty());
        assertEquals(List.of("polite:false"), exits, "no restart scheduled");
        assertFalse(sup.isRunning("polite"));

        sup.restart("polite");
        await(() -> restarted.contains("polite"));
        assertTrue(sup.isRunning("polite"));
        await(() -> count(log, "started") >= 2);
    }

    /**
     * Quitting stopped the processes one by one in a map's order, the homeserver anywhere among them, with 5 s each before
     * a kill. The bridges are asked together, and the homeserver only once they're gone, with a grace of its own.
     */
    @Test
    @DisabledOnOs(value = OS.WINDOWS, disabledReason = "no SIGTERM there: asking a process to end is TerminateProcess, as a kill is")
    void quittingStopsTheBridgesTogetherThenTheHomeserverWithItsGrace() throws Exception {
        Duration homeserverGrace = Duration.ofSeconds(30);
        sup.grace("homeserver", homeserverGrace);
        sup.stopLast("homeserver");
        for (String name : List.of("homeserver", "discord", "telegram")) {
            sup.start(name, dir, fake(name.equals("homeserver") ? "polite" : "stubborn"), dir.resolve(name + ".log"));
        }
        for (String name : List.of("homeserver", "discord", "telegram")) await(() -> contains(dir.resolve(name + ".log"), "started"));

        CompletableFuture<Void> quit = CompletableFuture.runAsync(sup::stopAll);
        // Both are asked while neither has ended (each waits for its grace): one after the other, the second would wait.
        await(() -> ending.contains("discord") && ending.contains("telegram"));
        assertFalse(ending.contains("homeserver"), "the homeserver waits for the bridges");
        assertEquals(2, graces().stream().filter(Supervisor.GRACE::equals).count(), "each bridge its grace");

        waits.forEach(w -> w.up().complete(null));
        quit.get();
        assertEquals("homeserver", ending.getLast());
        assertTrue(graces().contains(homeserverGrace), graces().toString());
        assertTrue(contains(dir.resolve("homeserver.log"), "goodbye"), "it ended cleanly, inside its grace");
        for (String name : List.of("homeserver", "discord", "telegram")) assertFalse(sup.isRunning(name), name);
    }

    /** A child JVM running {@link FakeService}: portable on macOS and Windows. */
    private static List<String> fake(String mode) {
        String java = ProcessHandle.current().info().command().orElse("java");
        return List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), mode);
    }

    /** Its database refused a write (the disk was full): the watchdog hears of it, to start it over once there's room. */
    @Test
    void aProcessSayingItCouldntWriteIsNoted() throws Exception {
        app.unichat.support.Storage storage = new app.unichat.support.Storage(() -> Long.MAX_VALUE, System::currentTimeMillis);
        Supervisor watched = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, null, storage);
        watched.listen(new Supervisor.Listener() {
            @Override public void logged(String name) { changes.changed(); }
        });
        String java = ProcessHandle.current().info().command().orElse("java");
        try {
            watched.start("telegram", dir, List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(), "run",
                    "{\"level\":\"error\",\"error\":\"database or disk is full\"}"), dir.resolve("t.log"));
            await(() -> storage.failing().contains("telegram"));
        } finally {
            watched.stopAll();
        }
    }

    @Test
    void runsAndLogsAndStops() throws Exception {
        Path log = dir.resolve("svc.log");
        sup.start("svc", dir, fake("run"), log);
        assertTrue(sup.isRunning("svc"));
        await(() -> contains(log, "started"));
        await(() -> !logged.isEmpty());
        assertEquals(java.util.Set.of("svc"), java.util.Set.copyOf(logged), "the listener is told whose line was logged");
        sup.stopAll();
        assertFalse(sup.isRunning("svc"));
    }

    /** The environment a service is started with reaches its process, and a restart keeps it; one started without any gets none of it. */
    @Test
    void theEnvironmentGivenReachesTheProcess() throws Exception {
        Path with = dir.resolve("with.log");
        Path without = dir.resolve("without.log");
        sup.start("with", dir, List.of(fake("env").get(0), "-cp", System.getProperty("java.class.path"), FakeService.class.getName(),
                "env", "GOGC"), with, java.util.Map.of("GOGC", "50"));
        sup.start("without", dir, List.of(fake("env").get(0), "-cp", System.getProperty("java.class.path"), FakeService.class.getName(),
                "env", "GOGC"), without);
        await(() -> contains(with, "env GOGC=50"));
        await(() -> contains(without, "env GOGC=") && !contains(without, "env GOGC=50"));
    }

    /** A bridge that crashes comes back with the same environment (Service keeps it for the relaunch). */
    @Test
    void aRestartKeepsTheEnvironment() throws Exception {
        Path log = dir.resolve("env-crash.log");
        sup.start("envcrash", dir, List.of(fake("x").get(0), "-cp", System.getProperty("java.class.path"), FakeService.class.getName(),
                "env-crash", "GOGC"), log, java.util.Map.of("GOGC", "50"));
        await(() -> !restarted.isEmpty());
        await(() -> sup.restarts("envcrash") >= 2);
        await(() -> count(log, "env GOGC=50") >= 2);
        assertTrue(Files.readString(log).split("env GOGC=50", -1).length - 1 >= 2, "the relaunch had the variable too: " + Files.readString(log));
    }

    @Test
    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    void aLogThatCantBeWrittenNeitherBlocksTheProcessNorEndsTheCopy() throws Exception {
        // The log path is a folder at first: every line fails, yet the output must keep being read (1 MB, far more
        // than a pipe holds) and, once the log can be written again, lines reach it.
        Path log = Files.createDirectory(dir.resolve("bridge.log"));
        String java = ProcessHandle.current().info().command().orElse("java");
        try (ServerSocket test = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            sup.start("chatty", dir, List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(),
                    "chatty", Integer.toString(test.getLocalPort())), log);
            try (Socket _ = test.accept()) { // it calls once its 1 MB is out, which only a reader makes possible
                Files.delete(log);
            } // closing it: go on
        }
        await(() -> contains(log, "after"));
        assertEquals(0, sup.restarts("chatty"), "the same process: its output was never closed under it");
    }

    @Test
    void personalDataNeverReachesTheLog() throws Exception {
        Path log = dir.resolve("bridge.log");
        String java = ProcessHandle.current().info().command().orElse("java");
        sup.start("wa", dir, List.of(java, "-cp", System.getProperty("java.class.path"), FakeService.class.getName(),
                "run", "{\"name\":\"Ana Perez\",\"message\":\"Connected\",\"jid\":\"573009998877@s.whatsapp.net\"}"), log);
        await(() -> contains(log, "Connected"));
        String text = Files.readString(log);
        assertFalse(text.contains("Ana Perez"), text);
        assertFalse(text.contains("573009998877"), text);
    }

    @Test
    void orphansFromAPreviousRunAreStopped() throws Exception {
        Path run = dir.resolve("run");
        // A Unichat that died starts nothing again: this one waits a day before a restart, and is stopped after the test.
        // With no wait it started the reaped process over, which wrote into the test's folder as JUnit deleted it.
        Supervisor first = new Supervisor(Duration.ofDays(1), Duration.ofDays(1), run, app.unichat.support.Storage.SHARED);
        others.add(first);
        first.start("svc", dir, fake("run"), dir.resolve("svc.log"));
        assertTrue(first.isRunning("svc"));
        long orphan = Long.parseLong(Files.readString(run.resolve("svc.pid")).strip().split(" ")[0]);
        // Unichat dies without stopping its children (forced quit, crash): the next run cleans up.
        Supervisor next = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, run, app.unichat.support.Storage.SHARED);
        others.add(next);
        next.reapOrphans();
        var left = ProcessHandle.of(orphan);
        if (left.isPresent()) left.orElseThrow().onExit().get();
        assertFalse(Files.exists(run.resolve("svc.pid")));
    }

    @Test
    void unrelatedProcessesAreNeverKilled() throws Exception {
        Path run = dir.resolve("run");
        Files.createDirectories(run);
        // A pid file pointing at this test's own JVM (not started by the supervisor): must survive.
        Files.writeString(run.resolve("svc.pid"), Long.toString(ProcessHandle.current().pid()));
        new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, run, app.unichat.support.Storage.SHARED).reapOrphans();
        assertTrue(ProcessHandle.current().isAlive());
        assertFalse(Files.exists(run.resolve("svc.pid")));
    }

    @Test
    void restartsAfterACrash() throws Exception {
        Path log = dir.resolve("crash.log");
        sup.start("crash", dir, fake("crash"), log);
        await(() -> sup.restarts("crash") >= 2);
        await(() -> !restarted.isEmpty());
        assertEquals(java.util.Set.of("crash"), java.util.Set.copyOf(restarted), "the listener is told whose process came back");
        assertTrue(Files.readString(log).split("started", -1).length - 1 >= 2, "log is appended across restarts");
    }

    @Test
    void stoppedServicesAreNotRestarted() throws Exception {
        sup.start("svc", dir, fake("run"), dir.resolve("svc.log"));
        assertTrue(sup.isRunning("svc"));
        sup.stop("svc");
        // The Supervisor handled the exit: with no restart scheduled, none can come.
        changes.until("the stopped process's exit handled", () -> exits.contains("svc:false") || exits.contains("svc:true"));
        assertEquals(List.of("svc:false"), exits, "no restart scheduled");
        assertFalse(sup.isRunning("svc"));
        assertEquals(0, sup.restarts("svc"));
    }

    private static int count(Path f, String s) {
        try {
            return Files.exists(f) ? Files.readString(f).split(java.util.regex.Pattern.quote(s), -1).length - 1 : 0;
        } catch (Exception e) {
            return 0;
        }
    }

    private static boolean contains(Path f, String s) {
        try {
            return Files.exists(f) && Files.readString(f).contains(s);
        } catch (Exception e) {
            return false;
        }
    }

    /** Until {@code cond} holds, checked again at each event of the Supervisor (a log line, an exit, a restart). */
    private void await(BooleanSupplier cond) throws InterruptedException {
        changes.until(cond);
    }
}
