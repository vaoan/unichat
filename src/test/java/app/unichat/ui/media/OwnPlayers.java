package app.unichat.ui.media;

import app.unichat.ui.FxWait;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

/** How a test waits for the players of its own files to be let go, before JUnit deletes them (Windows can't, open). */
final class OwnPlayers {
    private OwnPlayers() {}

    /**
     * Every player of a file in {@code dir} disposed, the disposing thread done with it, and every file of {@code dir} let go:
     * on Windows, a file JavaFX's media opened stays open after its player is disposed, until what holds it is collected
     * (JUnit failed every media test there deleting its folder: "being used by another process"). So each look deletes what
     * it can, and collects what's left over for the next.
     */
    static void letGo(Path dir) throws InterruptedException, ExecutionException {
        FxWait.until("every player of this test's files let go", () -> MediaPlayers.holding(dir) == 0);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
        // On the test's thread, never in a wait's condition (that runs on the UI thread, every frame): a try, a collection,
        // a frame for the UI thread to let go, and again. A folder that's gone fails at once.
        for (int tries = 0; !deleted(dir); tries++) {
            if (tries >= 100) throw new AssertionError("files of this test still held after " + tries + " collections: " + left(dir));
            System.gc(); // NOPMD: DoNotCallGarbageCollectionExplicitly, what holds the file closes it once collected
            FxWait.settled();
        }
    }

    private static List<Path> left(Path dir) {
        try (Stream<Path> all = Files.walk(dir)) {
            return all.filter(Files::isRegularFile).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Whether every file under {@code dir} could be deleted (its folders are JUnit's). */
    private static boolean deleted(Path dir) {
        boolean all = true;
        for (Path f : left(dir)) {
            try {
                Files.deleteIfExists(f);
            } catch (IOException stillOpen) {
                all = false;
            }
        }
        return all;
    }
}
