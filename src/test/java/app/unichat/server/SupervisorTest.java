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
    /** The graces the Supervisor gave, in order, and their ends: each one is up only when the test says so. */
    private final List<Duration> graces = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<CompletableFuture<Void>> graceUp = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Set when the test is done: whatever is still running is killed at once. */
    private volatile boolean over;
    private final Supervisor.Deadlines byHand = wait -> {
        graces.add(wait);
        CompletableFuture<Void> up = over ? CompletableFuture.completedFuture(null) : new CompletableFuture<>();
        graceUp.add(up);
        changes.changed();
        return up;
    };
    private final Supervisor sup = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, null, app.unichat.support.Storage.SHARED, byHand);
    /** Each exit the Supervisor handled: "name:true" when it scheduled a restart. */
    private final List<String> exits = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Whose lines were handed to their logs, who was started again and who was asked to end, in order. */
    private final List<String> logged = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> restarted = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> ending = new java.util.concurrent.CopyOnWriteArrayList<>();

    SupervisorTest() {
        sup.listen(new Supervisor.Listener() {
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
    }

    @AfterEach
    void stop() {
        over = true;
        graceUp.forEach(up -> up.complete(null));
        sup.stopAll();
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
        assertEquals(List.of(Supervisor.GRACE), graces);

        graceUp.getFirst().complete(null);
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
        assertFalse(graceUp.getFirst().isDone(), "it ended by itself, inside its grace");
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
        sup.stopsLast("homeserver", homeserverGrace);
        for (String name : List.of("homeserver", "discord", "telegram")) {
            sup.start(name, dir, fake(name.equals("homeserver") ? "polite" : "stubborn"), dir.resolve(name + ".log"));
        }
        for (String name : List.of("homeserver", "discord", "telegram")) await(() -> contains(dir.resolve(name + ".log"), "started"));

        CompletableFuture<Void> quit = CompletableFuture.runAsync(sup::stopAll);
        // Both are asked while neither has ended (each waits for its grace): one after the other, the second would wait.
        await(() -> ending.contains("discord") && ending.contains("telegram"));
        assertFalse(ending.contains("homeserver"), "the homeserver waits for the bridges");
        assertEquals(List.of(Supervisor.GRACE, Supervisor.GRACE), graces);

        graceUp.forEach(up -> up.complete(null));
        quit.get();
        assertEquals("homeserver", ending.getLast());
        assertEquals(homeserverGrace, graces.getLast());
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
        Supervisor first = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, run, app.unichat.support.Storage.SHARED);
        first.start("svc", dir, fake("run"), dir.resolve("svc.log"));
        assertTrue(first.isRunning("svc"));
        long orphan = Long.parseLong(Files.readString(run.resolve("svc.pid")).strip().split(" ")[0]);
        // Unichat dies without stopping its children (forced quit, crash): the next run cleans up.
        Supervisor next = new Supervisor(FIRST_BACKOFF, MAX_BACKOFF, run, app.unichat.support.Storage.SHARED);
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
