package app.unichat.ui.media;

import javafx.scene.media.MediaPlayer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a player let go is disposed at once ({@link MediaPlayers#nothingToWaitFor}), with no player: the rule alone. */
class LetGoRuleTest {
    @Test
    void oneStoppedOrGoneIsDisposedAtOnce() {
        assertTrue(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.STOPPED, false));
        assertTrue(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.HALTED, false));
        assertTrue(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.DISPOSED, false));
    }

    /** Windows: one that failed with ERROR_MEDIA_INVALID stays UNKNOWN and says nothing more; it waited out the limit. */
    @Test
    void oneThatFailedIsDisposedAtOnceWhateverItsStatus() {
        assertTrue(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.UNKNOWN, true));
        assertTrue(MediaPlayers.nothingToWaitFor(null, true), "a damaged file leaves it at null");
        assertTrue(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.PLAYING, true));
    }

    /** One still to get ready, or playing, may still start JavaFX's time updates: it's stopped and heard first. */
    @Test
    void oneThatMayStillPlayIsWaitedFor() {
        assertFalse(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.UNKNOWN, false));
        assertFalse(MediaPlayers.nothingToWaitFor(null, false));
        assertFalse(MediaPlayers.nothingToWaitFor(MediaPlayer.Status.PLAYING, false));
    }
}
