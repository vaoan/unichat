package app.unichat.ui.media;

import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Shortcuts;
import app.unichat.ui.Theme;
import javafx.application.Platform;
import javafx.geometry.Pos;
import app.unichat.support.I18n;
import app.unichat.codec.VideoTranscoder;
import app.unichat.codec.WebmStickers;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Video window: opens at once with a spinner while the file downloads, and plays it with its controls
 * ({@link VideoControls}: the keys too). Esc leaves full screen, then closes. A player that fails or ends far too early
 * gets more, up to {@link PlayerTries#TRIES}; what JavaFX still can't play goes through ffmpeg; failing that, it offers the
 * system's player. A moving picture (a GIF however it came, a video sticker) loops drawn frame by frame, with no video
 * controls and no native player.
 */
final class VideoViewer {
    static final String PLAYER = "video-player";
    private static final String WHERE = "video viewer";

    private final Stage stage = new Stage();
    private final StackPane screen = new StackPane();
    private final Consumer<Path> openElsewhere;
    private @Nullable MediaPlayer player;
    private @Nullable VideoControls controls;
    private @Nullable Runnable onSave;
    /** The players being tried for what shows now: an older one's failures are nobody's. */
    private @Nullable PlayerTries<MediaPlayer> tries;
    /** The failure screen's style class: a test waiting for the video to play stops at it. */
    static final String FAILED = "video-failed";
    /** "Repeat" as chosen on this video's bar: a player made again (it failed, it ended far too early) keeps it. */
    private boolean repeating;

    private VideoViewer(Consumer<Path> openElsewhere) {
        this.openElsewhere = openElsewhere;
    }

    /**
     * @param onSave        "Guardar como…" button (null: none)
     * @param openElsewhere opens the file in the system's player when this one can't
     */
    static Stage show(Window owner, CompletableFuture<Path> file, @Nullable String title, @Nullable Runnable onSave, Consumer<Path> openElsewhere) {
        return show(owner, file, title, onSave, openElsewhere, false);
    }

    /** @param movingPicture a GIF or video sticker ({@code Message.isMovingPicture}): it loops, drawn frame by frame */
    static Stage show(Window owner, CompletableFuture<Path> file, @Nullable String title, @Nullable Runnable onSave,
                      Consumer<Path> openElsewhere, boolean movingPicture) {
        VideoViewer v = new VideoViewer(openElsewhere);
        v.open(owner, title, onSave);
        long asked = System.nanoTime();
        var _ = file.whenComplete((p, err) -> Platform.runLater(() -> {
            if (!v.stage.isShowing()) return;
            if (err != null || p == null) {
                MediaLog.failed(WHERE, "not downloaded", null, asked, "failure screen");
                v.fail(I18n.t("video.downloadFailed"), null);
            } else {
                v.play(p, movingPicture);
            }
        }));
        return v.stage;
    }

    private void open(Window owner, @Nullable String title, @Nullable Runnable save) {
        this.onSave = save;
        ProgressIndicator spin = new ProgressIndicator();
        spin.setMaxSize(40, 40);
        screen.getChildren().add(spin);
        VBox.setVgrow(screen, Priority.ALWAYS);
        // The video's size follows the screen's, so the screen must not take its size from the video: a phone video
        // taller than the window held it at the video's height and pushed the controls out of the window.
        screen.setMinSize(0, 0);
        BorderPane root = new BorderPane(screen);
        root.getStyleClass().add("media-viewer");
        // Not owned by the main window: macOS gives an owned window no full screen of its own, and JavaFX hung on
        // setFullScreen. Its own window, then, with the app's icon (Windows shows it in the taskbar).
        if (owner instanceof Stage main) stage.getIcons().setAll(main.getIcons());
        stage.setTitle(title == null ? I18n.t("video.title") : title);
        Scene scene = new Scene(root, Math.min(900, owner.getWidth() * 0.8), Math.min(700, owner.getHeight() * 0.8));
        Theme.register(scene);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, this::onKey);
        stage.setScene(scene);
        stage.setOnHidden(e -> release());
        stage.show();
    }

    /**
     * What the file is, not what it was called: bridges can deliver a GIF for something labelled as a video. A moving
     * picture is drawn whatever its file (an MP4 too, through ffmpeg).
     */
    private void play(Path file, boolean movingPicture) {
        WebmStickers.WORKER.execute(() -> {
            boolean image = false;
            boolean webm = false;
            try {
                image = AnimatedImage.isGif(file) || AnimatedImage.isWebp(file);
                webm = app.unichat.support.ImageHeaders.isWebm(file);
            } catch (IOException e) {
                // read as a video, then
            }
            if (movingPicture || image) showPicture(file, !image && !webm);
            else Platform.runLater(() -> playVideo(file, file, true));
        });
    }

    /**
     * Its frames at their own size, looping, with nothing but the picture and its save button: a GIF has no time to move
     * through. An MP4's frames that can't be read (no ffmpeg, none to download, offline, ffmpeg turned it down) play
     * as a video instead; a GIF's, WebP's or WebM's file, which JavaFX can't play, is a failure.
     *
     * @param playable whether JavaFX could play its file (it isn't a GIF's, a WebP's or a WebM's)
     */
    private void showPicture(Path file, boolean playable) {
        long since = System.nanoTime();
        try {
            AnimatedImage.Frames frames = AnimatedImage.decodeForViewer(file);
            Platform.runLater(() -> {
                if (!stage.isShowing()) return;
                ImageView view = new ImageView();
                view.setPreserveRatio(true);
                view.fitWidthProperty().bind(screen.widthProperty());
                view.fitHeightProperty().bind(screen.heightProperty());
                view.setAccessibleText(I18n.t("video.title"));
                screen.getChildren().setAll(view);
                Runnable save = onSave;
                if (save != null) {
                    javafx.scene.layout.HBox bar = new javafx.scene.layout.HBox(VideoControls.saveButton(save));
                    bar.getStyleClass().add("video-controls");
                    bar.setAlignment(Pos.CENTER_RIGHT);
                    ((BorderPane) stage.getScene().getRoot()).setBottom(bar);
                }
                AnimatedImage.playInViewer(view, frames);
            });
        } catch (IOException e) {
            MediaLog.failed(WHERE, "frames not read (" + e.getClass().getSimpleName() + ")", file, since, playable ? "the player" : "failure screen");
            if (!playable) fail(I18n.t("video.openFailed"), file);
            else Platform.runLater(() -> {
                if (stage.isShowing()) playVideo(file, file, false);
            });
        }
    }

    /**
     * @param file what its players open: {@code original}, or the copy converted from it
     * @param original the person's own file, what "open elsewhere" hands to the system's player: never the converted copy,
     *                 the viewer's own stand-in for what JavaFX couldn't read
     * @param mayConvert when its players failed, try once more through ffmpeg
     */
    private void playVideo(Path file, Path original, boolean mayConvert) {
        PlayerTries<MediaPlayer> mine = new PlayerTries<>(WHERE, file, mayConvert ? "converting it" : "failure screen");
        tries = mine;
        mine.open(() -> stage.isShowing() && tries == mine, failed -> MediaPlayers.open(file, failed),
                (p, failed) -> show(p, original, failed), (p, gone) -> {
                    release();
                    preparing(); // its controls and picture go with it: nothing of a player being let go can be pressed
                    MediaPlayers.letGo(p, gone); // the one given: the one shown, or one that failed as it was made
                }, _ -> {
                    if (mayConvert) convertAndPlay(file);
                    else fail(I18n.t("video.unsupported"), original);
                });
    }

    /** {@code p} on the screen with its bar, asked to play; {@code failed} when it ends far too early; {@code original} is what "open elsewhere" opens. */
    private void show(MediaPlayer p, Path original, Consumer<String> failed) {
        player = p;
        stage.getProperties().put(PLAYER, p);
        MediaView view = new MediaView(p);
        view.setPreserveRatio(true);
        view.fitWidthProperty().bind(screen.widthProperty());
        view.fitHeightProperty().bind(screen.heightProperty());
        view.setAccessibleText(I18n.t("video.title"));
        screen.getChildren().setAll(view);
        VideoControls bar = new VideoControls(p, stage, view, screen, onSave, () -> openElsewhere.accept(original));
        bar.repeat(repeating);
        bar.onSeek(MediaPlayers.endsEarly(p, () -> failed.accept("ended early")));
        controls = bar;
        ((BorderPane) stage.getScene().getRoot()).setBottom(bar);
        MediaPlayers.play(p); // not ready yet: JavaFX plays it at READY
    }

    /** The spinner and "preparing…" instead of the video and its controls; returns its label, for what comes next. */
    private Label preparing() {
        ProgressIndicator spin = new ProgressIndicator();
        spin.setMaxSize(40, 40);
        Label what = new Label(I18n.t("video.preparing"));
        what.getStyleClass().add("video-message");
        VBox box = new VBox(12, spin, what);
        box.setAlignment(Pos.CENTER);
        screen.getChildren().setAll(box);
        ((BorderPane) stage.getScene().getRoot()).setBottom(null);
        return what;
    }

    private void convertAndPlay(Path file) {
        Label what = preparing();
        long since = System.nanoTime();
        WebmStickers.WORKER.execute(() -> {
            try {
                Path playable = VideoTranscoder.toPlayable(file, done ->
                        Platform.runLater(() -> what.setText(I18n.t("video.installingConverter", (int) (done * 100)))));
                Platform.runLater(() -> {
                    if (stage.isShowing()) playVideo(playable, file, false);
                });
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                MediaLog.failed(WHERE, "not converted (" + e.getClass().getSimpleName() + ")", file, since, "failure screen");
                fail(I18n.t("video.unsupported"), file);
            }
        });
    }

    /** Esc leaves full screen, then closes; the rest are the player's ({@link VideoControls#key}). */
    private void onKey(KeyEvent e) {
        if (Shortcuts.action(e, KeyState.of(KeyState.Zone.VIDEO)) == KeyAction.CLOSE) {
            if (stage.isFullScreen()) stage.setFullScreen(false);
            else stage.close();
            e.consume();
        } else if (controls != null && player != null && controls.key(e)) {
            e.consume();
        }
    }

    private void fail(String message, @Nullable Path file) {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(() -> fail(message, file));
            return;
        }
        release();
        ((BorderPane) stage.getScene().getRoot()).setBottom(null);
        Label l = new Label(message);
        l.getStyleClass().add("video-message");
        l.setWrapText(true);
        VBox box = new VBox(12, l);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add(FAILED); // what only the failure screen is: the conversion's box shares its label's class
        if (file != null) {
            Button elsewhere = new Button(I18n.t("video.openElsewhere"));
            elsewhere.getStyleClass().add("primary-button");
            elsewhere.setOnAction(e -> {
                openElsewhere.accept(file);
                stage.close();
            });
            box.getChildren().add(elsewhere);
        }
        screen.getChildren().setAll(box);
    }

    private void release() {
        VideoControls c = controls;
        if (c != null) {
            repeating = c.repeats(); // a player made again for this video keeps it
            c.dispose();
        }
        controls = null;
        MediaPlayer p = player;
        player = null;
        if (p != null) MediaPlayers.letGo(p);
    }
}
