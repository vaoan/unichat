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
        return new CoreStart(runs, () -> did.add("asked to show"), () -> {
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
        CoreStart s = new CoreStart(() -> false, () -> { }, () -> null, () -> now, () -> now = now.plusSeconds(1),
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
}
