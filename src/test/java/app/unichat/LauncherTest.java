package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** How Unichat starts: one per data folder, on every computer; a core of its own, then its window. */
class LauncherTest {
    /**
     * A second Unichat on a folder another holds (the app, or a core alone) ends and asks that one to show itself, on
     * macOS too: there a core alone started beside the app ran the same session twice.
     */
    @Test
    void aSecondUnichatOnAFolderHeldEndsOnEveryComputer(@TempDir Path dir) throws Exception {
        try (OneInstance _ = Present.of(OneInstance.claim(dir))) {
            assertTrue(Launcher.secondOn(dir));
            assertTrue(Files.exists(dir.resolve(OneInstance.SHOW)), "the first was asked to show itself");
        }
    }

    /** What the start did, in order. */
    private final List<String> did = new CopyOnWriteArrayList<>();
    private final ByteArrayOutputStream said = new ByteArrayOutputStream();
    /** A clock that moves only when the start pauses: no test waits for real time. */
    private Instant now = Instant.parse("2030-01-01T00:00:00Z");

    private CoreStart start(java.util.function.BooleanSupplier runs, java.util.function.BooleanSupplier alive) {
        return start(runs, () -> false, alive);
    }

    /** {@code held}: whether a core holds the folder (one still ending holds it without serving). */
    private CoreStart start(java.util.function.BooleanSupplier runs, java.util.function.BooleanSupplier held,
                            java.util.function.BooleanSupplier alive) {
        return new CoreStart(runs, held, () -> did.add("asked to show"), () -> {
            did.add("core started");
            return alive;
        }, () -> now, () -> now = now.plusSeconds(1), new PrintStream(said, true, StandardCharsets.UTF_8));
    }

    @Test
    void aPlainStartStartsTheCoreThenTheWindow() {
        AtomicInteger asked = new AtomicInteger();
        // The core says it runs on the third look: started, then waited for.
        CoreStart s = start(() -> asked.incrementAndGet() > 2, () -> true);
        assertEquals(CoreStart.Outcome.WINDOW, s.run());
        assertEquals(List.of("core started"), did);
        assertEquals(3, asked.get(), "it waited until the core served");
    }

    @Test
    void aCoreAlreadyRunningIsUsed() {
        CoreStart s = start(() -> true, () -> true);
        assertEquals(CoreStart.Outcome.SHOWN, s.run());
        assertEquals(List.of("asked to show"), did, "no second core: the one there opens its window");
    }

    @Test
    void aCoreThatNeverComesUpIsSaidAndEnds() {
        Instant started = now;
        CoreStart s = start(() -> false, () -> true);
        assertEquals(CoreStart.Outcome.FAILED, s.run());
        assertEquals(CoreStart.PATIENCE, Duration.between(started, now), "it gave up at its deadline, on the fake clock");
        assertTrue(said.toString(StandardCharsets.UTF_8).contains("didn't start"), said.toString(StandardCharsets.UTF_8));
    }

    @Test
    void aCoreThatEndedBeforeItWasReadyIsSaidAtOnce() {
        Instant started = now;
        CoreStart s = start(() -> false, () -> false);
        assertEquals(CoreStart.Outcome.FAILED, s.run());
        assertEquals(started, now, "no waiting for one that's gone");
        assertTrue(said.toString(StandardCharsets.UTF_8).contains("ended"), said.toString(StandardCharsets.UTF_8));
    }

    @Test
    void aCoreThatCouldNotStartIsSaid() {
        CoreStart s = new CoreStart(() -> false, () -> false, () -> { }, () -> null, () -> now, () -> now = now.plusSeconds(1),
                new PrintStream(said, true, StandardCharsets.UTF_8));
        assertEquals(CoreStart.Outcome.FAILED, s.run());
        assertTrue(said.toString(StandardCharsets.UTF_8).contains("couldn't start"), said.toString(StandardCharsets.UTF_8));
    }

    /** The default start: snapshots, tests, a page in the browser and {@code -Dunichat.oneProgram} stay one program. */
    @Test
    void onlyAPlainStartSplitsInTwo() {
        assertTrue(CoreStart.wanted(new String[0], false, false, false));
        assertFalse(CoreStart.wanted(new String[]{CoreMain.ARGUMENT}, false, false, false));
        assertFalse(CoreStart.wanted(new String[]{CoreWindow.ARGUMENT}, false, false, false));
        assertFalse(CoreStart.wanted(new String[0], true, false, false), "a snapshot");
        assertFalse(CoreStart.wanted(new String[0], false, true, false), "one program asked for");
        assertFalse(CoreStart.wanted(new String[0], false, false, true), "the web page beside the window");
    }

    @Test
    void afterTheCoreTheStartGoesOnAsItsWindow() {
        assertEquals(List.of("--passkey-probe", CoreWindow.ARGUMENT), List.of(Launcher.withWindow(new String[]{"--passkey-probe"})));
    }

    /** The core's steps, recorded; {@code holds}: whether it gets the folder. */
    private Launcher.CoreSteps steps(boolean holds) {
        return new Launcher.CoreSteps() {
            @Override public boolean first() {
                did.add("folder taken");
                return holds;
            }
            @Override public void log() { did.add("log"); }
            @Override public void recover(Recovery.Start start) { did.add("recovery after " + start.waitFor() + ", " + start.restarts() + " in a row"); }
            @Override public int run(PrintStream console, boolean openWindow) {
                did.add(openWindow ? "core runs, opening its window" : "core runs");
                return 0;
            }
        };
    }

    /**
     * The core holds the sync, which running out of memory once killed for good: it starts again by itself as the window
     * does, counting the restarts it was started with.
     */
    @Test
    void theCoreStartsAgainByItselfWhenItCantGoOn() {
        Recovery.Start start = Recovery.Start.of(new String[] {CoreMain.ARGUMENT, "--unichat-after=42:2"});
        assertEquals(0, Launcher.core(start, new PrintStream(said, true, StandardCharsets.UTF_8), steps(true)));
        assertEquals(List.of("folder taken", "log", "recovery after 42, 2 in a row", "core runs"), did);
    }

    /** A core started again while its window was open opens it once it runs: that window ended with the core before. */
    @Test
    void aCoreStartedAgainWithItsWindowOpenOpensIt() {
        Recovery.Start start = Recovery.Start.of(new String[] {CoreMain.ARGUMENT, Recovery.REOPEN, "--unichat-after=42:1"});
        assertEquals(0, Launcher.core(start, new PrintStream(said, true, StandardCharsets.UTF_8), steps(true)));
        assertEquals("core runs, opening its window", did.getLast());
    }

    @Test
    void aCoreOnAFolderHeldEndsBeforeAnythingElse() {
        assertEquals(1, Launcher.core(Recovery.Start.of(new String[] {CoreMain.ARGUMENT}), new PrintStream(said, true, StandardCharsets.UTF_8),
                steps(false)));
        assertEquals(List.of("folder taken"), did);
    }

    /** A start Recovery made waits for the run before it first of all, the plain start too, and goes on without the mark. */
    @Test
    void aStartAgainWaitsForTheRunBeforeFirst() {
        Recovery.Start start = Launcher.afterThePrevious(new String[] {"--unichat-after=42:1"}, s -> did.add("waited for " + s.waitFor()));
        assertEquals(List.of("waited for 42"), did);
        assertEquals(List.of(), List.of(start.args()));
    }

    /**
     * Quit, then opened again while the old core still stops (its folder still held, no longer serving): the start waits
     * for it to end, then starts a new one. It started a second core that found the folder held and ended with 1.
     */
    @Test
    void aCoreStillEndingIsWaitedForThenANewOneStarts() {
        AtomicInteger looks = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean started = new java.util.concurrent.atomic.AtomicBoolean();
        CoreStart s = new CoreStart(started::get, () -> started.get() || looks.incrementAndGet() <= 3, () -> did.add("asked to show"), () -> {
            did.add("core started");
            started.set(true);
            return () -> true;
        }, () -> now, () -> now = now.plusSeconds(1), new PrintStream(said, true, StandardCharsets.UTF_8));
        Instant before = now;
        assertEquals(CoreStart.Outcome.WINDOW, s.run());
        assertEquals(List.of("core started"), did);
        assertEquals(Duration.ofSeconds(3), Duration.between(before, now), "it waited for the old one to let the folder go");
    }

    @Test
    void aCoreThatNeverEndsIsSaidAndNoSecondStarts() {
        Instant before = now;
        CoreStart s = start(() -> false, () -> true, () -> true);
        assertEquals(CoreStart.Outcome.FAILED, s.run());
        assertEquals(List.of(), did, "no second core on a folder held");
        assertEquals(CoreStart.PATIENCE, Duration.between(before, now));
        assertTrue(said.toString(StandardCharsets.UTF_8).contains("still ending"), said.toString(StandardCharsets.UTF_8));
    }
}
