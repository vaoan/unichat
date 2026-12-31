package app.unichat.ui.media;

import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.media.MediaPlayer;
import javafx.util.Duration;

import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Watches a playing player for a stall ({@link Stall}): JavaFX's on Windows said PLAYING now and then with its time
 * standing still (a loop that never started over among them). While it says PLAYING its time is looked at every
 * {@link #CHECK}; at its end it isn't PLAYING (the viewer pauses it there; a clip in the chat loops), so no end is a
 * stall, nor is a pause. FX thread.
 */
final class StallWatch {
    /** How often a playing player's time is looked at. */
    static final Duration CHECK = Duration.seconds(1);

    /** What looks at a player's time again and again: {@code check} says whether to go on. */
    @FunctionalInterface
    interface Clock {
        void start(BooleanSupplier check);
    }

    /** The app's: a check every {@link #CHECK}, on the FX thread. */
    static final Clock EVERY_SECOND = check -> checking(CHECK, check);

    private static volatile Clock clock = EVERY_SECOND;
    /** Where a player is, as its checks read it (tests: one standing still, whatever the platform). */
    private static volatile Function<MediaPlayer, Duration> timeOf = MediaPlayer::getCurrentTime;
    /** Told when a player's checks stop because it no longer plays (tests). */
    private static volatile Consumer<MediaPlayer> stopped = p -> { };

    private StallWatch() {}

    /** A clock playing that runs {@code check} every {@code every} until it says no more. FX thread. */
    static Timeline checking(Duration every, BooleanSupplier check) {
        Timeline t = new Timeline();
        t.setCycleCount(Timeline.INDEFINITE);
        t.getKeyFrames().add(new KeyFrame(every, e -> {
            if (!check.getAsBoolean()) t.stop();
        }));
        t.play();
        return t;
    }

    /** Checks are made by {@code by} from now on, for players that start playing after (tests; {@link #EVERY_SECOND} back). */
    static void checkingWith(Clock by) { clock = by; }

    /** Checks read a player's time with {@code read} from now on (tests; {@code MediaPlayer::getCurrentTime} back). */
    static void readingTimeWith(Function<MediaPlayer, Duration> read) { timeOf = read; }

    /** {@code hook} is told of each player whose checks stopped because it no longer plays (tests). */
    static void whenChecksStop(Consumer<MediaPlayer> hook) { stopped = hook; }

    /** {@code p}, each time it plays, is watched until it no longer does: stalled, it's {@code broken} ("stalled"). */
    static void watch(MediaPlayer p, Consumer<String> broken) {
        Stall stall = new Stall();
        boolean[] watching = {false};
        BooleanSupplier check = () -> {
            if (p.getStatus() != MediaPlayer.Status.PLAYING || MediaPlayers.isLetGo(p)) {
                watching[0] = false; // started again by its next PLAYING
                stopped.accept(p);
                return false;
            }
            if (!stall.stillAt(timeOf.apply(p).toMillis())) return true;
            watching[0] = false;
            broken.accept("stalled");
            return false;
        };
        p.statusProperty().addListener((o, a, st) -> { // lesson-ok: player-status-heard-off-fx, FX thread only, it touches no screen
            if (!Platform.isFxApplicationThread() || st != MediaPlayer.Status.PLAYING || MediaPlayers.isLetGo(p)) return;
            stall.reset();
            if (watching[0]) return;
            watching[0] = true;
            clock.start(check);
        });
    }
}
