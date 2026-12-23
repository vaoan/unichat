package app.unichat.matrix;

import app.unichat.support.Os;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The core's memory never grows with the size of the whole sync (2026-12-22: the refresh of an 85 MB snapshot ran a
 * 1 GB core out of memory twice in a row, a tree of it hundreds of MB). Measured, not guessed: a JVM of its own with a
 * heap of {@link #HEAP} takes a ~100 MB sync in as the core does at start ({@link SyncMemoryProbe}), and the same
 * heap is far too little for the tree the core built before.
 */
class SyncMemoryTest {
    /** A few times what the model of this sync needs, a fraction of the sync. */
    static final String HEAP = "-Xmx96m";

    /** ~3 700 rooms as the person's account, ~27 KB each: about 100 MB of JSON. */
    static final SyncFixture ACCOUNT = new SyncFixture(3700, 6, 2100, "s1", 0, 0);

    @TempDir Path dir;

    @Test
    void theSnapshotLoadsAndAWholeSyncIsTakenInWithinAHeapSmallerThanTheSync() throws IOException, InterruptedException {
        Run run = probe("stream");
        assertEquals(0, run.exit, run.out);
        assertTrue(run.out.contains("rooms=3702"), run.out);
    }

    @Test
    void theTreeTheCoreBuiltBeforeRunsOutOfTheSameHeap() throws IOException, InterruptedException {
        Run run = probe("tree");
        assertEquals(3, run.exit, "out of memory: " + run.out);
    }

    private record Run(int exit, String out) {}

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    private Run probe(String how) throws IOException, InterruptedException {
        Path sync = ACCOUNT.write(dir.resolve("sync.json"));
        assertTrue(Files.size(sync) > 90L * 1024 * 1024, "a sync bigger than the heap: " + Files.size(sync));
        String java = Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
        Path out = dir.resolve(how + ".log");
        Process p = new ProcessBuilder(List.of(java, HEAP, "-XX:+ExitOnOutOfMemoryError", "-cp", System.getProperty("java.class.path"),
                "-Dunichat.dataDir=" + dir.resolve("data-" + how), "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true",
                SyncMemoryProbe.class.getName(), how, sync.toString()))
                .redirectErrorStream(true).redirectOutput(out.toFile()).start();
        try {
            int exit = p.waitFor();
            Files.delete(sync); // 100 MB: one at a time
            return new Run(exit, Files.readString(out));
        } finally {
            p.destroy(); // a test stopped mid-way never leaves it writing into the folder JUnit deletes
        }
    }
}
