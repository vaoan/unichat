package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.stream.Stream;

/**
 * A test's own players: the one a video viewer plays now, and how a test waits for them to be let go before JUnit deletes
 * their files (Windows can't, open).
 */
final class OwnPlayers {
    private OwnPlayers() {}

    /**
     * {@code viewer}'s player now (UI thread): on Windows a clip's first players may end early and be made again (or the
     * clip converted) after the first one played, so a player held from the start isn't the one the keys and the time are about.
     */
    static MediaPlayer current(Stage viewer) {
        return Present.of((MediaPlayer) viewer.getProperties().get(VideoViewer.PLAYER));
    }

    /**
     * Whether {@code viewer} gave up on its video (UI thread): its failure screen, never the conversion's (preparing,
     * installing the converter), whose label shares the failure's style.
     * A wait for it to play stops there, saying so, instead of running to JUnit's limit (Windows' player failing every try).
     */
    static boolean gaveUp(Stage viewer) {
        return viewer.getScene().getRoot().lookup("." + VideoViewer.FAILED) != null;
    }

    /** Whether {@code viewer}'s player now plays (UI thread). */
    static boolean plays(Stage viewer) {
        return viewer.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p && p.getStatus() == MediaPlayer.Status.PLAYING;
    }

    /** {@code viewer} playing ({@link #until}). Not on the UI thread. */
    static void playing(Stage viewer, String what) throws InterruptedException {
        until(viewer, what, () -> plays(viewer));
    }

    /**
     * Until {@code condition} (read on the UI thread); {@code viewer} giving up on its video fails at once with what it
     * showed (the log's "Media not shown" lines say why), never at JUnit's limit. Every wait on a viewer's video goes
     * through here. Not on the UI thread.
     */
    static void until(Stage viewer, String what, java.util.concurrent.Callable<Boolean> condition) throws InterruptedException {
        FxWait.until(what + ", or the viewer gives up", () -> gaveUp(viewer) || condition.call());
        String shown = FxWait.fx(() -> gaveUp(viewer) && viewer.getScene().getRoot().lookup("." + VideoViewer.FAILED + " .video-message")
                instanceof javafx.scene.control.Label l ? l.getText() : "");
        if (!shown.isEmpty()) throw new AssertionError("the viewer gave up before " + what + ": \"" + shown + "\" (see \"Media not shown\" above)");
    }

    /**
     * Every player of a file in {@code dir} disposed, the disposing thread done with it, and every file of {@code dir} let go:
     * on Windows, a file JavaFX's media opened stays open after its player is disposed, until what holds it is collected
     * (JUnit failed every media test there deleting its folder: "being used by another process"). So each look deletes what
     * it can, and collects what's left over for the next.
     */
    @SuppressFBWarnings(value = "DM_GC", justification = "what holds a file JavaFX's media opened closes it only once collected (Windows)")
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
