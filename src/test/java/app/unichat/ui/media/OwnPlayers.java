package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

/** How a test waits for the players of its own files to be let go, before JUnit deletes them (Windows can't, open). */
final class OwnPlayers {
    private OwnPlayers() {}

    /**
     * Every player of a file in {@code dir} disposed, the disposing thread done with it, and every file in {@code dir}
     * released. On Windows a disposed player's file stayed open a moment, and now and then until a collection let
     * JavaFX's reader go (CI's Windows: three of 35, still open three seconds on, closed by the next collection), and
     * JUnit couldn't delete the folder ("being used by another process").
     */
    static void letGo(Path dir) throws InterruptedException, ExecutionException {
        FxWait.until("every player of this test's files let go", () -> MediaPlayers.holding(dir) == 0);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
        FxWait.until("every file of this test's released", () -> {
            if (released(dir)) return true;
            collect();
            return false;
        });
    }

    /** What holds a disposed player's file open (JavaFX's reader) goes with a collection. */
    @SuppressFBWarnings(value = "DM_GC", justification = "what holds a disposed player's file open goes with a collection (as its NOPMD says)")
    private static void collect() {
        System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, what holds the file open goes with a collection
    }

    /**
     * Whether no file directly in {@code dir} is held open: each can be renamed and back, which Windows refuses while
     * one is open (as it refuses to delete it). Elsewhere it always can.
     */
    static boolean released(Path dir) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.toList()) {
                Path aside = f.resolveSibling(f.getFileName() + ".released");
                try {
                    Files.move(f, aside);
                } catch (IOException held) {
                    return false;
                }
                Files.move(aside, f);
            }
        }
        return true;
    }
}
