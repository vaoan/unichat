package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class ProcessesTest {
    /**
     * A child JVM started where JAVA_TOOL_OPTIONS is set says "Picked up JAVA_TOOL_OPTIONS: …" before anything of its
     * own: read as its answer, a bridge's setup failed with that line as the reason. A child never gets those variables.
     */
    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java, as a list, no shell")
    void aChildJvmsNoteAboutItsOptionsIsNeverReadAsItsAnswer() throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        ProcessBuilder b = new ProcessBuilder(java, "-version").redirectErrorStream(true);
        b.environment().put("JAVA_TOOL_OPTIONS", "-Dunichat.noted=1");
        b.environment().put("JDK_JAVA_OPTIONS", "-Dunichat.noted=2");
        Processes.Result r = Processes.capture(b, 60);
        assertTrue(r.finished());
        assertFalse(r.out().contains("Picked up"), r.out());
        assertTrue(r.out().contains("version"), "what it says of its own stays: " + r.out());
    }

    @TempDir Path dir;

    @BeforeAll
    static void needsAShell() { assumeFalse(Os.windows(), "these use sh"); }

    private static List<String> sh(String script) { return List.of("/bin/sh", "-c", script); }

    /** No limit of the test's own: a program that should end does, and JUnit's global timeout is the only one. */
    private static final long NO_LIMIT = Long.MAX_VALUE;
    /** A program that never ends on its own: only being stopped ends it. */
    private static final String FOREVER = "exec tail -f /dev/null";

    @Test
    void capturesStandardOutputWithoutTheErrors() throws Exception {
        Processes.Result r = Processes.capture(sh("echo respuesta; echo ruido >&2"), NO_LIMIT);
        assertTrue(r.ok());
        assertEquals("respuesta\n", r.out());
    }

    @Test
    void aFailureKeepsItsCodeAndOutput() throws Exception {
        Processes.Result r = Processes.capture(sh("echo algo; exit 3"), NO_LIMIT);
        assertTrue(r.finished());
        assertFalse(r.ok());
        assertEquals(3, r.exit());
        assertEquals("algo\n", r.out());
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void aBuilderCanMergeErrorsAndChooseTheFolder() throws Exception {
        Processes.Result r = Processes.capture(new ProcessBuilder(sh("echo uno; echo dos >&2; pwd -P"))
                .directory(dir.toFile()).redirectErrorStream(true), NO_LIMIT);
        assertEquals(List.of("uno", "dos", dir.toRealPath().toString()), r.out().lines().toList());
    }

    /** More than any pipe holds: if nobody read while it ran it would sit in write() until the timeout. */
    @Test
    void aFullPipeDoesntStickIt() throws Exception {
        Processes.Result r = Processes.capture(sh("head -c 3000000 /dev/zero"), NO_LIMIT);
        assertTrue(r.ok(), "exit " + r.exit());
        assertEquals(3_000_000, r.out().length());
    }

    @Test
    void outOfTimeItsKilled() throws Exception {
        // Never ending on its own and no time at all: returning at all means it was stopped.
        Processes.Result r = Processes.capture(sh(FOREVER), 0);
        assertFalse(r.finished());
        assertFalse(r.ok());
    }

    /** What the keychain and the login shell got wrong: reading to the end first means the timeout never comes. */
    @Test
    void aChildHoldingThePipeOpenDoesntHoldUs() throws Exception {
        // The child keeps the pipe open forever: if capture waited for the pipe, it would never return.
        Processes.Result r = Processes.capture(sh("tail -f /dev/null & echo $!; echo hecho"), NO_LIMIT);
        assertTrue(r.ok());
        List<String> lines = r.out().lines().toList();
        assertEquals("hecho", lines.get(1));
        ProcessHandle.of(Long.parseLong(lines.get(0))).ifPresent(ProcessHandle::destroyForcibly);
    }

    @Test
    void itGetsAnEmptyInput() throws Exception {
        assertEquals("fin\n", Processes.capture(sh("cat; echo fin"), NO_LIMIT).out());
    }

    @Test
    void quietRunsInItsFolderAndKeepsNothing() throws Exception {
        Processes.Result r = Processes.quiet(sh("echo x; echo y > hecho.txt; exit 2"), dir, NO_LIMIT);
        assertEquals(2, r.exit());
        assertEquals("", r.out());
        assertTrue(Files.exists(dir.resolve("hecho.txt")));
        assertFalse(Processes.quiet(sh(FOREVER), null, 0).finished());
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void itsInputIsWrittenWhileItRuns() throws Exception {
        // More than a pipe holds, to a program that talks first: written on its own, neither waits for the other.
        Processes.Result r = Processes.capture(new ProcessBuilder(sh("head -c 300000 /dev/zero; wc -c")),
                Processes.Limit.of(NO_LIMIT), "y".repeat(2_000_000), null);
        assertTrue(r.ok());
        assertEquals("2000000", r.out().substring(300_000).strip());
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void quietPastItsLimitItsKilledWhateverItsTotalTime() throws Exception {
        // It printed once, then nothing: with no silence allowed it's stopped though it had all the time in the world.
        Processes.Result r = Processes.capture(new ProcessBuilder(sh("echo hola; " + FOREVER)), Processes.Limit.whileTalking(0), null, null);
        assertFalse(r.finished());
    }

    @Test
    void theLastLinesThatSaySomething() {
        assertEquals("b | c | d", Processes.lastLines("a\n\nb\n  c  \nd\n\n", 3));
        assertEquals("d", Processes.lastLines("a\nd", 1));
        assertEquals("", Processes.lastLines("\n \n", 1));
    }

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a test runs its own tool (ffmpeg, mkfifo, sh, java) with its own fixed arguments; nothing from outside")
    void eachLineIsHandedOverAsItComesAndStillKept() throws Exception {
        List<String> lines = new java.util.ArrayList<>();
        Processes.Result r = Processes.capture(new ProcessBuilder(sh("printf 'uno\\n[download]  45.3%%\\rdos'")), NO_LIMIT, lines::add);
        assertEquals(List.of("uno", "[download]  45.3%", "dos"), lines, "a carriage return ends a line too (progress bars)");
        assertEquals("uno\n[download]  45.3%\rdos", r.out());
    }
}
