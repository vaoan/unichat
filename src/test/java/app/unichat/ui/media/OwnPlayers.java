package app.unichat.ui.media;

import app.unichat.ui.FxWait;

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
     * released. On Windows a disposed player's file stayed open until a collection let JavaFX's reader go, and JUnit
     * couldn't delete the folder ("being used by another process"): {@link FileRelease} collects once they're
     * disposed, so nothing here does (every test proves it), only has it not wait out its quiet.
     */
    static void letGo(Path dir) throws InterruptedException, ExecutionException {
        FxWait.until("every player of this test's files let go", () -> MediaPlayers.holding(dir) == 0);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
        FileRelease.waiting(java.time.Duration.ZERO, FileRelease.AT_MOST); // the test is done: no quiet to wait for
        try {
            FxWait.until("every file of this test's released", () -> released(dir));
        } finally {
            FileRelease.waiting(FileRelease.QUIET, FileRelease.AT_MOST);
        }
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
