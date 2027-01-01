package app.unichat.ui.media;

import app.unichat.ui.Showing;
import app.unichat.ui.Icons;
import app.unichat.ui.Theme;
import app.unichat.service.MediaSource;
import app.unichat.support.I18n;
import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.layout.VBox;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * A short clip playing by itself in the timeline: muted, looping, only while it's on screen (GIFs and video stickers are
 * drawn frame by frame instead, {@code Message.playsAsFrames}). List cells
 * come and go as you scroll, so a player exists only while its node is in the scene (native players are heavy, and GIFs
 * that were never let go of already ran the heap out once). Reduced motion: nothing plays until it's opened.
 */
final class InlineVideo extends StackPane {
    /** A quick scroll past shouldn't download and start every GIF on the way. */
    private static final Duration START_DELAY = Duration.millis(250);
    private static final String WHERE = "inline video";

    private final MediaSource svc;
    private final @Nullable String url;
    private final Supplier<Node> onFailure;
    private final MediaView view = new MediaView();
    private final PauseTransition start = new PauseTransition(START_DELAY);
    private final Timeline visibility = new Timeline(new KeyFrame(Duration.seconds(1), e -> followVisibility()));
    /** Behind a sheet it pauses at once: its frames under the card's shadow made the Mac flash black. */
    private final Runnable coverChanged = this::followVisibility;
    private @Nullable MediaPlayer player;
    private @Nullable PlayerTries tries;
    /** Whether it plays the copy ffmpeg made ({@link PlayableCopy}): its players failing, the file chip comes. */
    private boolean copied;
    /** "Preparing the video…", shown while its next player is waited for or its copy made, until one plays. */
    private final VBox preparing = preparingBox();
    /** The copy being made: stopped when it's let go. */
    private @Nullable Future<?> copying;
    private long generation;

    /** @param onFailure what to show instead when the video can't play (it replaces the video) */
    InlineVideo(MediaSource svc, @Nullable String url, double width, double height, Supplier<Node> onFailure) {
        this.svc = svc;
        this.url = url;
        this.onFailure = onFailure;
        view.setFitWidth(width);
        view.setFitHeight(height);
        view.setPreserveRatio(true);
        getChildren().add(view);
        visibility.setCycleCount(Timeline.INDEFINITE);
        start.setOnFinished(e -> load());
        if (Theme.reduceMotion()) {
            getChildren().add(Icons.icon(Icons.PLAY, 28));
            return;
        }
        // Its native player only while it can be seen: a closed window keeps its scene, and the video played on.
        Showing.whileShowing(this, start::playFromStart, this::release);
    }

    @Nullable MediaPlayer player() { return player; }

    private void load() {
        long mine = ++generation;
        long asked = System.nanoTime();
        var _ = svc.media(url, 0, 0).whenComplete((p, err) -> Platform.runLater(() -> {
            if (mine != generation || getScene() == null) return; // released meanwhile
            if (err != null || p == null) {
                MediaLog.failed(WHERE, "not downloaded", null, asked, "file chip");
                failed();
            } else {
                tries = new PlayerTries(WHERE, p);
                copied = false;
                play(p);
            }
        }));
    }

    private void play(Path file) {
        long mine = generation;
        MediaPlayer p = MediaPlayers.open(file, why -> {
            if (mine == generation) didntPlay(file, why);
        });
        if (mine != generation) return; // failed at once, and tried again or fell back meanwhile
        player = p;
        if (p == null) return;
        p.setMute(true);
        p.setCycleCount(MediaPlayer.INDEFINITE);
        MediaPlayers.endsEarlyOrStalls(p, why -> {
            if (mine == generation) didntPlay(file, why);
        });
        MediaPlayers.onStatus(p, st -> {
            if (st == MediaPlayer.Status.PLAYING && mine == generation) getChildren().remove(preparing);
        });
        view.setMediaPlayer(p);
        MediaPlayers.play(p);
        visibility.playFromStart();
        AnimatedImage.watchCover(coverChanged);
        followVisibility();
    }

    private void followVisibility() {
        if (player == null) return;
        boolean shown = AnimatedImage.seen(this);
        boolean playing = player.getStatus() == MediaPlayer.Status.PLAYING;
        if (shown && !playing) MediaPlayers.play(player);
        else if (!shown && playing) player.pause();
    }

    /** Its player failed: fresh ones a moment apart ({@link PlayerTries}), then a copy ffmpeg made, then the fallback. */
    private void didntPlay(Path file, String why) {
        PlayerTries t = tries;
        if (t == null) return;
        boolean copy = copied;
        release();
        tries = t;
        copied = copy;
        long mine = generation;
        getChildren().add(preparing); // the next player, or the copy: either says so until it plays
        t.failed(why, copy ? "file chip" : "converting it", () -> {
            if (mine == generation && getScene() != null) play(file);
        }, () -> {
            if (copy) failed();
            else convert(file);
        });
    }

    /** Its players kept failing: a copy ffmpeg made plays instead, with players of its own ({@link PlayableCopy}). */
    private void convert(Path file) {
        long mine = generation;
        if (!getChildren().contains(preparing)) getChildren().add(preparing);
        copying = PlayableCopy.make(PlayableCopy.For.CHAT, WHERE, file, d -> { }, copy -> {
            if (mine != generation || getScene() == null) return; // released meanwhile
            tries = new PlayerTries(WHERE, copy);
            copied = true;
            play(copy);
        }, "file chip", () -> {
            if (mine == generation) failed();
        });
    }

    private void failed() {
        release();
        getChildren().setAll(onFailure.get());
    }

    private void release() {
        generation++;
        tries = null;
        copied = false;
        getChildren().remove(preparing);
        if (copying != null) copying.cancel(true);
        copying = null;
        start.stop();
        visibility.stop();
        AnimatedImage.unwatchCover(coverChanged);
        view.setMediaPlayer(null);
        if (player != null) MediaPlayers.letGo(player);
        player = null;
    }

    /** A spinner and "Preparing the video…", over the clip's place. */
    private static VBox preparingBox() {
        ProgressIndicator spin = new ProgressIndicator();
        spin.setMaxSize(28, 28);
        spin.setAccessibleText(I18n.t("video.preparing"));
        Label what = new Label(I18n.t("video.preparing"));
        what.setWrapText(true);
        VBox box = new VBox(6, spin, what);
        box.setAlignment(javafx.geometry.Pos.CENTER);
        box.setMouseTransparent(true); // a press still opens the clip
        return box;
    }
}
