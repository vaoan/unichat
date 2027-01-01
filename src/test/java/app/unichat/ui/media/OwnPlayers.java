package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
     * Every player of a file in {@code dir} disposed, the disposing thread done with it, every copy being made of one
     * over, and every file in {@code dir} released. On Windows a disposed player's file stayed open until a collection let JavaFX's reader go, and JUnit
     * couldn't delete the folder ("being used by another process"): {@link FileRelease} collects once they're
     * disposed, so nothing here does (every test proves it), only has it not wait out its quiet ({@code dueNow}).
     */
    static void letGo(Path dir) throws InterruptedException, ExecutionException {
        FxWait.until("every player of this test's files let go", () -> MediaPlayers.holding(dir) == 0);
        var _ = MediaPlayers.LET_GO.submit(() -> { }).get(); // lesson-ok: test-future-join (its letting go has ended)
        // A copy cancelled as its video was let go is over only once its thread is: its ffmpeg read the clip until then
        // (Windows CI: JUnit couldn't delete the folder, "clip-160x120.mp4 … being used by another process").
        PlayableCopy.settled(PlayableCopy.For.CHAT);
        PlayableCopy.settled(PlayableCopy.For.VIEWER);
        FileRelease.dueNow(); // the test is done: no quiet to wait for
        FileRelease.settled();
        FxWait.until("every file of this test's released", () -> released(dir));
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
