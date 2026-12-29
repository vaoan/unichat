package app.unichat.wire;

import app.unichat.support.Os;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The core's memory never grows with how many calls arrive at once (2026-12-23: with the Java window open, a 1 GB core
 * ran out of memory a minute after start, ~60 buffers of 13 MB live, each twice the 6.5 MB chat list). Measured, not
 * guessed: a JVM of its own with a heap of {@link #HEAP} answers {@link WireMemoryProbe#WINDOWS} calls for the whole
 * list at once, on connections kept open, as the core does ({@link WireMemoryProbe}).
 */
class WireMemoryTest {
    /** A third of what the answers weigh together, a tenth of what the connections held before. */
    static final String HEAP = "-Xmx128m";

    @TempDir Path dir;

    @Test
    void aBurstOfCallsForTheWholeListIsAnsweredAndTheOpenConnectionsKeepNothingOfIt() throws IOException, InterruptedException {
        Run run = probe(WireServer.Limits.DEFAULT.answering());
        assertEquals(0, run.exit, run.out);
        Matcher said = Pattern.compile("answer=(\\d+) used=(\\d+) connections=(\\d+)").matcher(run.out);
        assertTrue(said.find(), run.out);
        assertTrue(app.unichat.Present.of(app.unichat.support.Numbers.longOf(said.group(1))) > 6_000_000L, "an answer as big as the person's: " + run.out);
        assertEquals(WireMemoryProbe.WINDOWS, (int) app.unichat.Present.of(app.unichat.support.Numbers.intOf(said.group(3))), run.out);
        // Each connection held twice the biggest answer it wrote (the JDK's buffer): 40 of them, 500 MB.
        assertTrue(app.unichat.Present.of(app.unichat.support.Numbers.longOf(said.group(2))) < 48, "what's left after a collection, in MB, with every connection open: " + run.out);
    }

    @Test
    void answersBuiltAllAtOnceRunOutOfTheSameHeap() throws IOException, InterruptedException {
        Run run = probe(WireMemoryProbe.WINDOWS);
        assertEquals(3, run.exit, "out of memory: " + run.out);
    }

    private record Run(int exit, String out) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    private Run probe(int answering) throws IOException, InterruptedException {
        String java = Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
        Path out = dir.resolve(answering + ".log");
        // As many threads run at once as there are calls, whatever the computer's processors: built all at once is all at once.
        Process p = new ProcessBuilder(List.of(java, HEAP, "-XX:+ExitOnOutOfMemoryError", "-Djdk.virtualThreadScheduler.parallelism=" + WireMemoryProbe.WINDOWS,
                "-cp", System.getProperty("java.class.path"),
                "-Dunichat.dataDir=" + dir.resolve("data"), "-Djava.io.tmpdir=" + dir, "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true",
                WireMemoryProbe.class.getName(), String.valueOf(answering)))
                .redirectErrorStream(true).redirectOutput(out.toFile()).start();
        try {
            return new Run(p.waitFor(), Files.readString(out));
        } finally {
            p.destroy(); // a test stopped mid-way never leaves it writing into the folder JUnit deletes
        }
    }
}
