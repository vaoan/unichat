package app.unichat.ui.media;

import app.unichat.ui.FxWait;
import javafx.scene.media.MediaPlayer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Whether JavaFX's player plays good clips again, before a run the platform spoiled runs again: on Windows its
 * failures come in clusters (five runs, one right after another, all failed inside one on CI), and a run made in one
 * tells nothing. Fresh players of a good clip until {@link #IN_A_ROW} in a row play it through, looping, with no
 * failure, early end or stall ({@link MediaPlayers#endsEarlyOrStalls}: early ends were most of a cluster), {@link #AT_MOST}
 * at most.
 */
final class PlatformPlays {
    /** How many players in a row must play for the cluster to be over. */
    static final int IN_A_ROW = 3;
    /** The longest a run waits for the platform to play again: past it, it fails saying so. */
    static final Duration AT_MOST = Duration.ofSeconds(90);

    private static @Nullable Path clip;
    private static final AtomicInteger PROBES = new AtomicInteger();

    private PlatformPlays() {}

    /** Until {@link #IN_A_ROW} fresh players in a row play a good clip; fails past {@link #AT_MOST}. Not the FX thread. */
    static void again() {
        PROBES.incrementAndGet();
        assertTimeoutPreemptively(AT_MOST, () -> {
            Path good = clip();
            int inARow = 0;
            while (inARow < IN_A_ROW) inARow = plays(good) ? inARow + 1 : 0;
        }, "JavaFX's player didn't play a good clip " + IN_A_ROW + " times in a row again");
    }

    /** How many times {@link #again} was asked (its test: before a run's own {@code @BeforeEach}). */
    static int probes() { return PROBES.get(); }

    /** One good clip for the whole run of tests, in its temp folder (left there: a player's file can't go on Windows at once). */
    private static synchronized Path clip() throws IOException {
        if (clip == null) {
            Path dir = Files.createTempDirectory("platform-plays");
            clip = TestClips.mp4(dir.resolve("good.mp4"), 64, 48, 25);
        }
        return clip;
    }

    /** Whether a fresh player of {@code good}, looping, plays it through once, rather than failing; let go either way. */
    private static boolean plays(Path good) throws InterruptedException {
        AtomicBoolean failed = new AtomicBoolean();
        MediaPlayer p = FxWait.fx(() -> MediaPlayers.open(good, why -> failed.set(true)));
        if (p == null) return false;
        try {
            FxWait.onFx(() -> {
                p.setCycleCount(MediaPlayer.INDEFINITE);
                p.setMute(true);
                MediaPlayers.endsEarlyOrStalls(p, why -> failed.set(true));
                MediaPlayers.play(p);
            });
            FxWait.until("played through or failed", () -> failed.get() || p.getCurrentCount() >= 1);
            return !failed.get();
        } finally {
            FxWait.onFx(() -> MediaPlayers.letGo(p));
        }
    }
}
