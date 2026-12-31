package app.unichat.ui.media;

import app.unichat.ui.FxWait;

import java.nio.file.Path;
import java.util.concurrent.ExecutionException;

/** How a test waits for the players of its own files to be let go, before JUnit deletes them (Windows can't, open). */
final class TestPlayers {
    private TestPlayers() {}

    /** Every player of a file in {@code dir} disposed, and the disposing thread done with it. */
    static void letGo(Path dir) throws InterruptedException, ExecutionException {
        FxWait.until("every player of this test's files let go", () -> MediaPlayers.holding(dir) == 0);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
    }
}
