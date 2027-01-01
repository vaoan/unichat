package app.unichat.ui.media;

import app.unichat.support.Formats;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.ui.Shortcuts;
import app.unichat.model.FileNames;
import app.unichat.support.I18n;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.animation.PauseTransition;
import javafx.embed.swing.SwingFXUtils;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.Slider;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.media.MediaPlayer;
import javafx.scene.media.MediaView;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.util.Locale;

/**
 * The video window's controls, as a desktop player has them: play, ten seconds back and forward, position, volume,
 * speed, repeat, see it again at the end, full screen (controls hide while it plays), always on top, save the video or
 * the frame on screen, and the system's player. The keys are YouTube's (see {@link #key}).
 */
final class VideoControls extends VBox {
    static final double[] RATES = {0.25, 0.5, 0.75, 1, 1.25, 1.5, 1.75, 2};
    private static final double SKIP = 10;
    private static final double ARROW_SKIP = 5;
    private static final double FRAME = 1.0 / 30;
    /** How much ↑ and ↓ change the volume, and the arrows on its slider. */
    private static final double VOLUME_STEP = 0.1;
    /** Volume and speed carry over to the next video while Unichat is open. */
    private static double lastVolume = 1;
    private static double lastRate = 1;

    /** The next video starts at full volume and normal speed, as Unichat's first does (tests). FX thread. */
    static void forgetWhatCarriesOver() {
        lastVolume = 1;
        lastRate = 1;
    }

    private final MediaPlayer p;
    private final Stage stage;
    private final MediaView view;
    private final StackPane screen;
    private final Button toggle;
    private final Button mute;
    private final Button repeat;
    private final Button full;
    private final Button onTop;
    private final Slider volume = new Slider(0, 1, lastVolume);
    private final MenuButton speed = new MenuButton();
    private final ToggleGroup rates = new ToggleGroup();
    private final Node replay;
    private final PauseTransition idle = new PauseTransition(Duration.seconds(2.5));
    /** Following the window's full screen while it's the window's bar; a bar replaced (a player made again) stops. */
    private final javafx.beans.value.ChangeListener<Boolean> fullScreen = (o, a, on) -> fullScreenChanged(on);
    /** Who hears where the person moved it ({@link MediaPlayers.Reached#seekedTo}). */
    private java.util.function.Consumer<Duration> seeked = to -> { };
    /** Who hears it start over ("watch again"): its time round begins again. */
    private Runnable restarted = () -> { };
    private boolean ended;
    private boolean disposed;
    private final Stepping stepping = new Stepping();

    /** @param onSave saves the video (null: no button); {@code openElsewhere} hands it to the system's player */
    VideoControls(MediaPlayer p, Stage stage, MediaView view, StackPane screen, @Nullable Runnable onSave, Runnable openElsewhere) {
        super(6);
        this.p = p;
        this.stage = stage;
        this.view = view;
        this.screen = screen;
        getStyleClass().add("video-controls");

        toggle = Icons.iconButton(Icons.PAUSE, I18n.t("video.pause"), this::togglePlay);
        Button back = Icons.iconButton(Icons.REWIND, I18n.t("video.back10"), () -> seekBy(-SKIP));
        Button forward = Icons.iconButton(Icons.FAST_FORWARD, I18n.t("video.forward10"), () -> seekBy(SKIP));
        mute = Icons.iconButton(Icons.VOLUME, I18n.t("video.mute"), this::toggleMute);
        volume.setAccessibleText(I18n.t("video.volume"));
        volume.setBlockIncrement(VOLUME_STEP); // a Slider's own is 10: on 0..1, one arrow went from whole to silent
        volume.setPrefWidth(90);
        volume.setMinWidth(60);
        p.volumeProperty().bind(volume.valueProperty());
        volume.valueProperty().addListener((o, a, v) -> lastVolume = v.doubleValue()); // NOPMD: AssignmentToNonFinalStatic, the volume the next video starts at
        repeat = Icons.iconButton(Icons.REPEAT, I18n.t("video.repeat"), this::toggleRepeat);
        Button frame = Icons.iconButton(Icons.CAMERA, I18n.t("video.saveFrame"), this::saveFrame);
        Button elsewhere = Icons.iconButton(Icons.EXTERNAL, I18n.t("video.openElsewhere"), openElsewhere);
        onTop = Icons.iconButton(Icons.PIN, I18n.t("video.onTop"), this::toggleOnTop);
        full = Icons.iconButton(Icons.FULLSCREEN, I18n.t("video.fullScreen"), this::toggleFullScreen);
        speedMenu();

        Label time = new Label(Formats.clock(0));
        time.getStyleClass().add("video-time");
        time.setMinWidth(USE_PREF_SIZE);
        HBox.setMargin(time, new javafx.geometry.Insets(0, 0, 0, 8));
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox buttons = new HBox(4, toggle, back, forward, mute, volume, time, grow, speed, repeat, frame);
        if (onSave != null) buttons.getChildren().add(saveButton(onSave));
        buttons.getChildren().addAll(elsewhere, onTop, full);
        buttons.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(position(time), buttons);

        replay = replayButton();
        p.setRate(lastRate);
        p.setOnRepeat(this::reapplyRate);
        MediaPlayers.onStatus(p, st -> showPlaying(st == MediaPlayer.Status.PLAYING && !ended));
        p.setOnEndOfMedia(() -> {
            if (p.getCycleCount() == MediaPlayer.INDEFINITE) return;
            ended = true;
            p.pause();
            showPlaying(false);
            if (!screen.getChildren().contains(replay)) screen.getChildren().add(replay);
        });
        stage.fullScreenProperty().addListener(fullScreen);
        stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH); // Esc is ours: VideoViewer
        stage.setFullScreenExitHint(I18n.t("video.fullScreenHint"));
        idle.setOnFinished(e -> hideWhileWatching());
        screen.setOnMouseMoved(e -> wake());
        setOnMouseMoved(e -> wake());
        view.setOnMouseClicked(e -> {
            togglePlay(); // a double click also toggles twice: it keeps playing, as YouTube does
            if (e.getClickCount() == 2) toggleFullScreen();
        });
    }

    /** The bar above the buttons: drag or click to move, the arrows move 5 s when it has the focus. */
    private Node position(Label time) {
        Slider position = new Slider(0, 1, 0);
        position.setAccessibleText(I18n.t("video.position"));
        position.getStyleClass().add("video-position");
        HBox.setHgrow(position, Priority.ALWAYS);
        boolean[] fromPlayer = {false};
        p.currentTimeProperty().addListener((o, a, now) -> {
            double total = p.getTotalDuration().toSeconds();
            time.setText(Formats.clock(now.toSeconds()) + " / " + Formats.clock(total));
            if (position.isValueChanging() || !(total > 0)) return; // NOPMD: LogicInversion, !(x > 0) is also true for NaN, an unknown length
            fromPlayer[0] = true;
            position.setValue(now.toSeconds() / total);
            fromPlayer[0] = false;
        });
        // A click on the track changes the value without "changing": seek on every value the player didn't set.
        position.valueProperty().addListener((o, a, v) -> {
            if (!fromPlayer[0] && !position.isValueChanging()) seekTo(v.doubleValue());
        });
        position.valueChangingProperty().addListener((o, a, moving) -> {
            if (!moving) seekTo(position.getValue());
        });
        return position;
    }

    @SuppressFBWarnings(value = "FE_FLOATING_POINT_EQUALITY", justification = "the speeds are the menu's own constants, and lastRate is one of them")
    private void speedMenu() {
        speed.getStyleClass().add("video-speed");
        for (double r : RATES) {
            RadioMenuItem item = new RadioMenuItem(rateLabel(r));
            item.setToggleGroup(rates);
            item.setSelected(r == lastRate);
            item.setOnAction(e -> setRate(r));
            speed.getItems().add(item);
        }
        showRate(lastRate);
    }

    private Node replayButton() {
        Button b = new Button(I18n.t("video.replay"), Icons.icon(Icons.REPLAY, 28));
        b.getStyleClass().add("video-replay");
        b.setOnAction(e -> replay());
        StackPane.setAlignment(b, Pos.CENTER);
        return b;
    }

    // ------------------------------------------------------------------ actions

    void togglePlay() {
        if (ended) {
            replay();
        } else if (p.getStatus() == MediaPlayer.Status.PLAYING) {
            p.pause();
        } else {
            play();
        }
    }

    /** It plays: a frame step still on its way is over (it would take the clip's moving time for its landing). */
    private void play() {
        stepping.stop();
        MediaPlayers.play(p);
    }

    void replay() {
        ended = false;
        restarted.run();
        screen.getChildren().remove(replay);
        p.seek(Duration.ZERO);
        play();
        reapplyRate();
        // Drawn now: where the player never stopped at the end (its pause there not taken yet), no status change follows
        // to say it plays, and the button kept "watch again" while it played.
        showPlaying(p.getStatus() == MediaPlayer.Status.PLAYING);
    }

    /**
     * Starting over, the native player goes back to 1x while {@code getRate()} keeps saying the chosen speed, so
     * setting it to the same value would do nothing: go through 1 to make it take.
     */
    private void reapplyRate() {
        double r = p.getRate();
        if (r == 1) return;
        p.setRate(1);
        p.setRate(r);
    }

    void seekBy(double seconds) {
        seekToSeconds(p.getCurrentTime().toSeconds() + seconds);
    }

    /** {@code fraction} of the video, 0 to 1. */
    void seekTo(double fraction) {
        seekToSeconds(fraction * p.getTotalDuration().toSeconds());
    }

    /** The viewer's save button, its bar's or a moving picture's. */
    static Button saveButton(Runnable save) {
        return Icons.iconButton(Icons.DOWNLOAD, I18n.t("video.save"), save);
    }

    /** {@code heard} is told each place the person moves it to. */
    void onSeek(MediaPlayers.Reached heard) {
        seeked = heard::seekedTo;
        restarted = heard::restarted;
    }

    /** It's no longer the window's bar (its player let go): it stops following the window. */
    void dispose() {
        stage.fullScreenProperty().removeListener(fullScreen);
        screen.setOnMouseMoved(null);
        idle.stop();
        stepping.stop();
        disposed = true;
    }

    /** Whether it still follows the window (tests). */
    boolean listening() { return !disposed; }

    private void seekToSeconds(double s) {
        stepping.stop(); // the person moved it: a step forward still on its way is over
        seekAt(s);
    }

    /** {@code s} seconds in, told to {@code seeked}; a "watch again" there goes. */
    private void seekAt(double s) {
        double total = p.getTotalDuration().toSeconds();
        double to = clamp(s, total);
        seeked.accept(Duration.seconds(to));
        if (ended && to < total) {
            ended = false;
            screen.getChildren().remove(replay);
            showPlaying(p.getStatus() == MediaPlayer.Status.PLAYING);
        }
        p.seek(Duration.seconds(to));
    }

    /**
     * One frame (about 1/30 s) back or forward, paused: to stop at the exact moment. It steps from where the pause
     * landed: pressed while it plays, the pause is heard later (PAUSED comes by an event), and a step taken from the
     * moving time took the clip's own running as its landing and stopped on the key frame before. On macOS a paused
     * seek lands on the key frame at or before where it was asked (a clip with one a second went from 15.03 back to
     * 15.0): a step forward that hasn't got past where it began asks further, until it has, the video ends, it plays
     * again or another step or seek comes.
     */
    void frameStep(int dir) {
        stepping.stop();
        p.pause();
        stepping.begin(dir);
    }

    /** Whether a frame step is still on its way: waiting for its pause, or going further (tests). FX thread. */
    boolean stepping() { return stepping.running; }

    /** What a step forward still on its way does at a pulse ({@link #step}). */
    enum Step { DONE, WAIT, FURTHER }

    /**
     * Pulses a paused seek's time may stay the same before it's taken as landed: one snapped back to the same key frame
     * reads just what the one before did.
     */
    static final int PATIENCE = 3;

    /**
     * A step forward's next move, from where it began ({@code from}), what it last asked ({@code to}), the time read now
     * and at the pulse before, and how many pulses that read stayed the same. Done once past {@code from}, playing, or at
     * the end; else further, but only once the last seek landed (the read changed, or stayed {@link #PATIENCE} pulses):
     * one more frame each pulse piled up frames while a paused seek took longer than a pulse. Never "it plays": the
     * play paths stop it ({@link #play}), and a status read here said PLAYING while the pause was on its way.
     */
    static Step step(double from, double to, double read, double lastRead, int unchanged, double total) {
        if (read > from || to >= total) return Step.DONE;
        return Double.compare(read, lastRead) == 0 && unchanged < PATIENCE ? Step.WAIT : Step.FURTHER;
    }

    /**
     * Pulses a step waits for its pause to be heard (PAUSED) before it steps from where the time is anyway: a player
     * that never says so still steps.
     */
    static final int PAUSE_WITHIN = 30;

    /**
     * A frame step ({@link #frameStep}): first its pause heard, then one frame from there, then, forward, further until
     * it's past where it began; its paused time is the player's own, read each pulse. Each ask goes twice as far as the
     * one before: one that snaps to the key frame before lands on the next key frame in a few asks, not one per frame.
     */
    private final class Stepping extends javafx.animation.AnimationTimer {
        private int dir;
        private boolean running;
        private boolean pausing;
        private int waited;
        private double from;
        private double by;
        private double to;
        private double lastRead;
        private int unchanged;

        @Override
        public void start() {
            running = true;
            super.start();
        }

        @Override
        public void stop() {
            running = false;
            super.stop();
        }

        /** A step of {@code direction} (1 or -1) once the pause asked for is heard; at once if it's paused already. */
        void begin(int direction) {
            dir = direction;
            pausing = true;
            waited = 0;
            if (p.getStatus() == MediaPlayer.Status.PAUSED) stepFrom(p.getCurrentTime().toSeconds());
            if (pausing) start();
        }

        /** One frame from {@code start}, where the pause landed; forward, followed until it's past it. */
        private void stepFrom(double start) {
            pausing = false;
            seekAt(start + dir * FRAME);
            if (dir < 0) {
                stop();
                return;
            }
            from = start;
            by = FRAME;
            to = start + by;
            lastRead = start;
            unchanged = 0;
            start();
        }

        @Override
        public void handle(long now) {
            if (pausing) {
                if (p.getStatus() == MediaPlayer.Status.PAUSED || ++waited >= PAUSE_WITHIN) stepFrom(p.getCurrentTime().toSeconds());
                return;
            }
            double total = p.getTotalDuration().toSeconds();
            double read = p.getCurrentTime().toSeconds();
            Step next = step(from, to, read, lastRead, unchanged, total);
            unchanged = Double.compare(read, lastRead) == 0 ? unchanged + 1 : 0;
            lastRead = read;
            if (next == Step.DONE) {
                stop();
            } else if (next == Step.FURTHER) {
                unchanged = 0;
                by *= 2;
                to = from + by;
                Duration at = Duration.seconds(clamp(to, total));
                seeked.accept(at);
                p.seek(at);
            }
        }
    }

    void volumeBy(double delta) {
        volume.setValue(Math.max(0, Math.min(1, volume.getValue() + delta)));
        if (p.isMute() && delta > 0) toggleMute();
    }

    void toggleMute() {
        p.setMute(!p.isMute());
        mute.setGraphic(Icons.icon(p.isMute() ? Icons.VOLUME_OFF : Icons.VOLUME, 18));
        mute.setAccessibleText(I18n.t(p.isMute() ? "video.unmute" : "video.mute"));
        mute.getTooltip().setText(mute.getAccessibleText());
    }

    void rateStep(int dir) {
        setRate(nextRate(p.getRate(), dir));
    }

    private void setRate(double r) {
        lastRate = r;
        p.setRate(r);
        showRate(r);
    }

    private void showRate(double r) {
        speed.setText(rateLabel(r));
        speed.setAccessibleText(I18n.t("video.speed", rateLabel(r)));
        rates.getToggles().forEach(t -> t.setSelected(((RadioMenuItem) t).getText().equals(rateLabel(r))));
    }

    /** Whether it starts over at its end: what a player made again for the same video keeps ({@link #repeat}). */
    boolean repeats() {
        return p.getCycleCount() == MediaPlayer.INDEFINITE;
    }

    /** Repeating or not, as chosen for the player before this one. */
    void repeat(boolean on) {
        if (repeats() != on) toggleRepeat();
    }

    private void toggleRepeat() {
        boolean on = p.getCycleCount() != MediaPlayer.INDEFINITE;
        p.setCycleCount(on ? MediaPlayer.INDEFINITE : 1);
        if (on && ended) replay();
        Nodes.style(repeat, "active", on);
        repeat.setAccessibleText(I18n.t(on ? "video.repeatOff" : "video.repeat"));
        repeat.getTooltip().setText(repeat.getAccessibleText());
    }

    void toggleFullScreen() {
        stage.setFullScreen(!stage.isFullScreen());
    }

    private void toggleOnTop() {
        stage.setAlwaysOnTop(!stage.isAlwaysOnTop());
        Nodes.style(onTop, "active", stage.isAlwaysOnTop());
        onTop.setAccessibleText(I18n.t(stage.isAlwaysOnTop() ? "video.onTopOff" : "video.onTop"));
        onTop.getTooltip().setText(onTop.getAccessibleText());
    }

    /** The picture on screen, as big as the video is, to a PNG the person chooses. */
    private void saveFrame() {
        boolean playing = p.getStatus() == MediaPlayer.Status.PLAYING;
        p.pause();
        javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
        double scale = p.getMedia().getWidth() > 0 && view.getBoundsInLocal().getWidth() > 0
                ? p.getMedia().getWidth() / view.getBoundsInLocal().getWidth() : 1;
        params.setTransform(javafx.scene.transform.Transform.scale(scale, scale));
        javafx.scene.image.WritableImage img = view.snapshot(params, null);
        FileChooser fc = new FileChooser();
        fc.setTitle(I18n.t("video.saveFrame"));
        fc.setInitialFileName(frameName(stage.getTitle(), p.getCurrentTime().toSeconds()));
        fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("PNG", "*.png"));
        File f = fc.showSaveDialog(stage);
        if (f != null) {
            try {
                javax.imageio.ImageIO.write(SwingFXUtils.fromFXImage(img, null), "png", f);
            } catch (java.io.IOException e) {
                System.err.println("Could not save the frame: " + e);
            }
        }
        if (playing) play();
    }

    // ------------------------------------------------------------------ what shows

    private void showPlaying(boolean playing) {
        String icon = ended ? Icons.REPLAY : playing ? Icons.PAUSE : Icons.PLAY;
        toggle.setGraphic(Icons.icon(icon, 18));
        toggle.setAccessibleText(I18n.t(ended ? "video.replay" : playing ? "video.pause" : "video.play"));
        toggle.getTooltip().setText(toggle.getAccessibleText());
        if (playing) wake();
        else showControls(true);
    }

    private void fullScreenChanged(boolean on) {
        full.setGraphic(Icons.icon(on ? Icons.FULLSCREEN_EXIT : Icons.FULLSCREEN, 18));
        full.setAccessibleText(I18n.t(on ? "video.exitFullScreen" : "video.fullScreen"));
        full.getTooltip().setText(full.getAccessibleText());
        wake();
    }

    /** The mouse moved or a key was pressed: the controls show, and in full screen hide again after a while. */
    void wake() {
        showControls(true);
        idle.playFromStart();
    }

    private void hideWhileWatching() {
        boolean watching = stage.isFullScreen() && p.getStatus() == MediaPlayer.Status.PLAYING && !isHover();
        if (watching) showControls(false);
    }

    private void showControls(boolean on) {
        setOpacity(on ? 1 : 0);
        setMouseTransparent(!on);
        screen.setCursor(on ? Cursor.DEFAULT : Cursor.NONE);
    }

    /** Where the keyboard is in the player: on a button (Space presses it) or the volume (the arrows move it). */
    KeyState state(KeyEvent e) {
        if (e.getTarget() instanceof javafx.scene.control.ButtonBase) return KeyState.of(KeyState.Zone.VIDEO, KeyState.Flag.ON_BUTTON);
        if (e.getTarget() == volume) return KeyState.of(KeyState.Zone.VIDEO, KeyState.Flag.ON_SLIDER);
        return KeyState.of(KeyState.Zone.VIDEO);
    }

    /** The player's keys, as the core names them; true when it was one. Esc (full screen, then close) is the window's. */
    boolean key(KeyEvent e) {
        wake();
        KeyAction a = Shortcuts.action(e, state(e));
        if (a.seekPart() >= 0) {
            seekTo(a.seekPart()); // that many tenths in, as the core says
            return true;
        }
        return act(a);
    }

    /** What {@code a} does to the video; false when it does nothing. */
    private boolean act(KeyAction a) {
        switch (a) {
            case PLAY_PAUSE -> togglePlay();
            case SEEK_BACK, SEEK_FORWARD -> seekBy(a == KeyAction.SEEK_BACK ? -ARROW_SKIP : ARROW_SKIP);
            case SKIP_BACK, SKIP_FORWARD -> seekBy(a == KeyAction.SKIP_BACK ? -SKIP : SKIP);
            case LOUDER, QUIETER -> volumeBy(a == KeyAction.LOUDER ? VOLUME_STEP : -VOLUME_STEP);
            case MUTE -> toggleMute();
            case FULL_SCREEN -> toggleFullScreen();
            case FASTER, SLOWER -> rateStep(a == KeyAction.FASTER ? 1 : -1);
            case FRAME_NEXT, FRAME_PREVIOUS -> frameStep(a == KeyAction.FRAME_NEXT ? 1 : -1);
            case TO_START, TO_END -> seekTo(a == KeyAction.TO_START ? 0 : 1);
            default -> {
                return false;
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ pure, tested

    /** The next speed up ({@code dir} 1) or down (-1) from {@code current}; stays at the ends. */
    static double nextRate(double current, int dir) {
        int at = 0;
        for (int i = 0; i < RATES.length; i++) if (Math.abs(RATES[i] - current) < Math.abs(RATES[at] - current)) at = i;
        return RATES[Math.max(0, Math.min(RATES.length - 1, at + dir))];
    }

    /** "1×", "1.5×", "0.25×". */
    static String rateLabel(double r) {
        String s = String.format(Locale.ROOT, "%.2f", r).replaceAll("0+$", "").replaceAll("\\.$", "");
        return s + "×";
    }

    /** Within the video; before its length is known, anywhere from 0. */
    static double clamp(double seconds, double total) {
        double s = Math.max(0, seconds);
        return total > 0 ? Math.min(s, total) : s;
    }

    /** "clip.mp4" at 65.4 s → "clip-1m05s.png". */
    static String frameName(@Nullable String title, double seconds) {
        String base = FileNames.safe(title == null ? "" : title.replaceAll("\\.[A-Za-z0-9]{1,5}$", ""));
        if (base.isEmpty()) base = "video";
        long s = (long) Math.max(0, seconds);
        return base + "-" + (s / 60) + "m" + String.format(Locale.ROOT, "%02d", s % 60) + "s.png";
    }
}
