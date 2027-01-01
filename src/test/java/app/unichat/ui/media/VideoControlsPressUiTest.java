package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.Waits;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestTemplate;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The video player as a person uses it: each control of its bar pressed with the pointer, its speed menu, its keys. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class VideoControlsPressUiTest {
    /** The clip's length: long enough for every jump to land inside it. */
    private static final int SECONDS = 30;

    @TempDir
    Path dir;
    private @Nullable PersonStage owner;
    private @Nullable Stage viewer;
    private final AtomicInteger saves = new AtomicInteger();
    private final List<Path> elsewhere = new CopyOnWriteArrayList<>();

    @BeforeEach
    void open() throws Exception {
        // The viewer opens centred on it at 80 %: small enough that the speed menu, under its button, fits the headless
        // screen (1000 x 1000; a window past its edge throws on the UI thread).
        owner = PersonStage.show(new StackPane(), 1000, 600);
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(owner).close();
        } finally {
            FxWait.onFx(() -> {
                if (viewer != null) viewer.close();
            });
            OwnPlayers.letGo(dir); // Windows: no player still holds a file JUnit deletes
        }
    }

    private Person person() {
        return Present.of(owner).person;
    }

    /** A clip of {@link #SECONDS} s, small, so it's quick to make. */
    private Path clip() throws java.io.IOException {
        Path f = dir.resolve("clip.mp4");
        var enc = org.jcodec.api.awt.AWTSequenceEncoder.createSequenceEncoder(f.toFile(), 25);
        for (int i = 0; i < SECONDS * 25; i++) { // 25 a second: a frame step (1/30 s) lands on another frame
            BufferedImage img = new BufferedImage(64, 48, BufferedImage.TYPE_3BYTE_BGR);
            Graphics2D g = img.createGraphics();
            g.setColor(new Color(i % 255, 80, 160));
            g.fillRect(0, 0, 64, 48);
            g.dispose();
            enc.encodeImage(img);
        }
        enc.finish();
        return f;
    }

    /** The viewer playing the clip. */
    private void playing() throws java.io.IOException, InterruptedException {
        playing(clip());
    }

    /** The viewer playing {@code clip}, of {@link #SECONDS} s. */
    private void playing(Path clip) throws InterruptedException {
        Stage v = FxWait.fx(() -> VideoViewer.show(Present.of(owner).stage, CompletableFuture.completedFuture(clip), "clip",
                saves::incrementAndGet, elsewhere::add));
        viewer = v;
        OwnPlayers.playing(v, "the video plays");
        FxWait.until("its length known", () -> p().getTotalDuration().toSeconds() > SECONDS - 1);
        FxWait.settled();
        GoodClipsPlay.Tries.holding(); // the player it presses: one made in its place (Windows) spoils the run
    }

    /** The viewer's player now (UI thread): never one held from the start, which Windows may have replaced. */
    private MediaPlayer p() {
        return OwnPlayers.current(Present.of(viewer));
    }

    /**
     * The viewer's node that {@code is} picks, found now, inside {@link OwnPlayers#until}: a player made again (Windows'
     * early ends, #32's tries) takes the last one's picture and bar down, so what's pressed is found again before each
     * press, never held across a wait ("not on screen"), and a viewer that gave up fails with what it showed.
     */
    private <N extends Node> N onViewer(String what, Class<N> type, java.util.function.Predicate<Node> is) throws InterruptedException {
        Stage v = Present.of(viewer);
        List<N> found = new CopyOnWriteArrayList<>();
        OwnPlayers.until(v, what + " on the viewer", () -> {
            found.clear();
            v.getScene().getRoot().lookupAll("*").stream().filter(n -> type.isInstance(n) && PersonWindow.shown(n) && is.test(n))
                    .findFirst().ifPresent(n -> found.add(type.cast(n)));
            return !found.isEmpty();
        });
        return found.getFirst();
    }

    private Button button(String text) throws InterruptedException {
        return onViewer("\"" + text + "\"", Button.class, n -> PersonWindow.says(n, text));
    }

    private Slider slider(String text) throws InterruptedException {
        return onViewer("\"" + text + "\"", Slider.class, n -> PersonWindow.says(n, text));
    }

    private javafx.scene.media.MediaView picture() throws InterruptedException {
        return onViewer("its picture", javafx.scene.media.MediaView.class, n -> true);
    }

    private Node speed() throws InterruptedException {
        return onViewer("its speed button", Node.class, n -> n.getStyleClass().contains("video-speed"));
    }

    /** Pressed as a person does, after checking it says what it is and the keyboard can reach it. */
    private void press(String text) throws InterruptedException {
        Button b = button(text);
        Person.reachable(b);
        person().press(b);
    }

    private double at() throws InterruptedException {
        return FxWait.fx(() -> p().getCurrentTime().toSeconds());
    }

    private void reaches(double seconds, String what) throws InterruptedException {
        Waits.until(what + " (at " + seconds + " s)", () -> Math.abs(p().getCurrentTime().toSeconds() - seconds) < 0.4,
                () -> "at " + p().getCurrentTime().toSeconds() + " of " + p().getTotalDuration().toSeconds() + ", " + p().getStatus());
    }

    /** Where {@code tenths} of the clip are, by its length as the player says it. */
    private double tenths(int tenths) throws InterruptedException {
        return FxWait.fx(() -> p().getTotalDuration().toSeconds() * tenths / 10);
    }

    /** What the play/pause button says now, the first of the bar's; none while no bar shows (a player made again). UI thread. */
    private @Nullable String toggleSays() {
        return Present.of(viewer).getScene().getRoot().lookupAll(".button").stream()
                .map(Node::getAccessibleText)
                .filter(t -> List.of(I18n.t("video.play"), I18n.t("video.pause"), I18n.t("video.replay")).contains(t))
                .findFirst().orElse(null);
    }

    private boolean toggleSays(String text) {
        return text.equals(toggleSays());
    }

    private void paused() throws InterruptedException {
        press(I18n.t("video.pause"));
        FxWait.until("paused", () -> p().getStatus() == MediaPlayer.Status.PAUSED);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"media/VideoControls.java:VideoControls.video.pause", "media/VideoControls.java:VideoControls.video.back10", "media/VideoControls.java:VideoControls.video.forward10",
            "media/VideoControls.java:VideoControls.view.setOnMouseClicked"})
    void playPauseAndTheTenSecondJumps() throws Exception {
        playing();
        paused();
        press(I18n.t("video.play"));
        FxWait.until("plays again", () -> p().getStatus() == MediaPlayer.Status.PLAYING);
        paused();
        double t = at();
        press(I18n.t("video.forward10"));
        reaches(t + 10, "ten seconds on");
        press(I18n.t("video.back10"));
        reaches(t, "ten seconds back");
        person().press(picture());
        FxWait.until("a click on the picture plays", () -> p().getStatus() == MediaPlayer.Status.PLAYING);
        person().press(picture());
        FxWait.until("and pauses", () -> p().getStatus() == MediaPlayer.Status.PAUSED);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"media/VideoControls.java:VideoControls.video.mute", "media/VideoControls.java:VideoControls.video.repeat", "media/VideoControls.java:VideoControls.video.onTop",
            "media/VideoControls.java:VideoControls.video.fullScreen"})
    void theTogglesTurnOnAndOff() throws Exception {
        playing();
        Stage v = Present.of(viewer);
        press(I18n.t("video.mute"));
        assertTrue(FxWait.fx(() -> p().isMute()), "muted");
        press(I18n.t("video.unmute"));
        assertFalse(FxWait.fx(() -> p().isMute()), "and back");
        press(I18n.t("video.repeat"));
        assertEquals(MediaPlayer.INDEFINITE, (int) FxWait.fx(() -> p().getCycleCount()), "repeats");
        press(I18n.t("video.repeatOff"));
        assertEquals(1, (int) FxWait.fx(() -> p().getCycleCount()), "once");
        press(I18n.t("video.onTop"));
        assertTrue(FxWait.fx(v::isAlwaysOnTop), "on top");
        press(I18n.t("video.onTopOff"));
        assertFalse(FxWait.fx(v::isAlwaysOnTop), "not on top");
        // At the screen's corner first: the headless screen copies a window's last frame at its place, and one leaving full
        // screen at 1000 x 1000 where the viewer was ran past the screen's edge (IndexOutOfBounds on the UI thread).
        FxWait.onFx(() -> {
            v.setX(0);
            v.setY(0);
        });
        press(I18n.t("video.fullScreen"));
        FxWait.until("full screen", v::isFullScreen);
        press(I18n.t("video.exitFullScreen"));
        FxWait.until("a window again", () -> !v.isFullScreen());
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"media/VideoControls.java:VideoControls.saveButton", "media/VideoControls.java:VideoControls.video.openElsewhere", "media/VideoControls.java:VideoControls.video.saveFrame"})
    void saveOpenElsewhereAndSaveTheFrame() throws Exception {
        playing();
        press(I18n.t("video.save"));
        assertEquals(1, saves.get(), "the video's own save");
        press(I18n.t("video.openElsewhere"));
        FxWait.until("handed to the system's player", () -> elsewhere.size() == 1);
        assertEquals(dir.resolve("clip.mp4"), elsewhere.getFirst());
        press(I18n.t("video.saveFrame"));
        assertEquals(MediaPlayer.Status.PAUSED, FxWait.fx(() -> p().getStatus()), "paused on the frame to save");
        // The headless platform has no file dialog: reaching it is the button's doing (the dialog is the system's).
        List<Throwable> thrown = person().takeErrors();
        assertTrue(thrown.stream().allMatch(e -> e instanceof UnsupportedOperationException), "only the missing dialog: " + thrown);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"media/VideoControls.java:speed", "media/VideoControls.java:speedMenu.item"})
    void theSpeedMenuStaysOpenWhileThePointerGoesToItAndSetsTheSpeed() throws Exception {
        playing();
        Person.reachable(speed());
        Person pp = person();
        try {
            Person.Opened menu = pp.opens(speed()).staysWhilePointerLeaves();
            assertEquals(java.util.Arrays.stream(VideoControls.RATES).mapToObj(VideoControls::rateLabel).toList(), FxWait.fx(menu::texts));
            menu.choose(VideoControls.rateLabel(1.5));
            menu.closed();
            assertEquals(1.5, FxWait.fx(() -> p().getRate()), 1e-6, "the speed chosen");
            pp.opens(speed()).dismiss();
            assertEquals(1.5, FxWait.fx(() -> p().getRate()), 1e-6, "Esc chose nothing");
        } finally {
            Person.Opened back = pp.opens(speed());
            back.choose(VideoControls.rateLabel(1)); // the next video starts at the speed last chosen: leave it at 1×
            back.closed();
        }
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"media/VideoControls.java:replayButton.video.replay", "key:TO_END", "key:TO_START"})
    void atTheEndWatchAgainPlaysItFromTheStart() throws Exception {
        playing();
        Person pp = person();
        pp.keys(KeyCode.END);
        Button replay = onViewer("watch again, at the end", Button.class, n -> n.getStyleClass().contains("video-replay"));
        Person.accessible(replay);
        pp.press(replay);
        Waits.until("plays from the start, and its button says so", () -> p().getStatus() == MediaPlayer.Status.PLAYING
                && Present.of(viewer).getScene().getRoot().lookup(".video-replay") == null && toggleSays(I18n.t("video.pause")),
                () -> p().getStatus() + ", the toggle says " + toggleSays());
        paused();
        pp.keys(KeyCode.DIGIT5);
        reaches(tenths(5), "halfway");
        pp.keys(KeyCode.HOME);
        reaches(0, "Home: the start");
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"key:PLAY_PAUSE", "key:SEEK_0", "key:SEEK_10", "key:SEEK_20", "key:SEEK_30", "key:SEEK_40", "key:SEEK_50",
            "key:SEEK_60", "key:SEEK_70", "key:SEEK_80", "key:SEEK_90", "key:SEEK_BACK", "key:SEEK_FORWARD", "key:SKIP_BACK",
            "key:SKIP_FORWARD"})
    void theKeysPauseAndMoveThroughIt() throws Exception {
        playing();
        Person pp = person();
        pp.keys(KeyCode.K);
        FxWait.until("K pauses", () -> p().getStatus() == MediaPlayer.Status.PAUSED);
        KeyCode[] digits = {KeyCode.DIGIT0, KeyCode.DIGIT1, KeyCode.DIGIT2, KeyCode.DIGIT3, KeyCode.DIGIT4, KeyCode.DIGIT5,
                KeyCode.DIGIT6, KeyCode.DIGIT7, KeyCode.DIGIT8, KeyCode.DIGIT9};
        for (int tenths = 9; tenths >= 0; tenths--) {
            pp.keys(digits[tenths]);
            reaches(tenths(tenths), tenths + ": that many tenths in");
        }
        pp.keys(KeyCode.DIGIT3);
        double three = tenths(3);
        reaches(three, "3");
        pp.keys(KeyCode.RIGHT);
        reaches(three + 5, "→ five on");
        pp.keys(KeyCode.LEFT);
        reaches(three, "← five back");
        pp.keys(KeyCode.L);
        reaches(three + 10, "L ten on");
        pp.keys(KeyCode.J);
        reaches(three, "J ten back");
        pp.keys(KeyCode.K);
        FxWait.until("K plays", () -> p().getStatus() == MediaPlayer.Status.PLAYING);
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers({"key:MUTE", "key:LOUDER", "key:QUIETER", "key:FASTER", "key:SLOWER", "key:FRAME_NEXT", "key:FRAME_PREVIOUS"})
    void theKeysChangeTheSoundTheSpeedAndStepFrames() throws Exception {
        playing();
        Person pp = person();
        pp.keys(KeyCode.M);
        assertTrue(FxWait.fx(() -> p().isMute()), "M mutes");
        pp.keys(KeyCode.M);
        assertFalse(FxWait.fx(() -> p().isMute()), "and back");
        double volume = FxWait.fx(() -> p().getVolume());
        pp.keys(KeyCode.DOWN);
        assertEquals(volume - 0.1, FxWait.fx(() -> p().getVolume()), 1e-6, "↓ quieter");
        pp.keys(KeyCode.UP);
        assertEquals(volume, FxWait.fx(() -> p().getVolume()), 1e-6, "↑ louder");
        double rate = FxWait.fx(() -> p().getRate());
        pp.keys(KeyCode.SHIFT, KeyCode.PERIOD);
        assertEquals(VideoControls.nextRate(rate, 1), FxWait.fx(() -> p().getRate()), 1e-6, "> faster");
        pp.keys(KeyCode.SHIFT, KeyCode.COMMA);
        assertEquals(rate, FxWait.fx(() -> p().getRate()), 1e-6, "< slower (and the next video starts at it again)");
        pp.keys(KeyCode.DIGIT5);
        reaches(tenths(5), "halfway");
        double t = at();
        pp.keys(KeyCode.PERIOD);
        Waits.until(". pauses one frame on", () -> p().getStatus() == MediaPlayer.Status.PAUSED && p().getCurrentTime().toSeconds() > t,
                () -> "from " + t + " to " + p().getCurrentTime().toSeconds() + ", " + p().getStatus());
        double next = at();
        pp.keys(KeyCode.COMMA);
        Waits.until(", one frame back", () -> p().getCurrentTime().toSeconds() < next, () -> "from " + next + " to " + p().getCurrentTime().toSeconds());
    }

    /**
     * "." pressed while it plays steps from where the pause landed. The pause is heard later (PAUSED comes by an event):
     * the step took the clip's own running for its landing, stopped there, and macOS's paused seek put it on the key
     * frame before, up to 2 s behind where it was paused.
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aFrameStepPressedWhileItPlaysLandsPastWhereItPaused() throws Exception {
        playing(TestClips.sparseKeyFrames(dir.resolve("keys.mp4"), SECONDS));
        // Well between two key frames (one every 2 s), so the one before is far behind where it pauses.
        double[] before = new double[1];
        Waits.until("playing between two key frames", () -> {
            before[0] = p().getCurrentTime().toSeconds();
            return p().getStatus() == MediaPlayer.Status.PLAYING && before[0] > 2 && before[0] % 2 > 0.5 && before[0] % 2 < 1;
        }, () -> "at " + before[0] + ", " + p().getStatus());
        person().keys(KeyCode.PERIOD);
        Waits.until("the step done, paused", () -> !stepping() && p().getStatus() == MediaPlayer.Status.PAUSED,
                () -> "at " + p().getCurrentTime().toSeconds() + ", " + p().getStatus());
        double landed = at();
        assertTrue(landed > before[0], "a frame on from where it paused, not the key frame before: from " + before[0] + " to " + landed);
    }

    /** Playing again ends a frame step still on its way: one going further would move the clip as it plays. */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void playingAgainEndsAFrameStepOnItsWay() throws Exception {
        playing();
        paused();
        assertEquals(List.of(true, false), FxWait.fx(() -> {
            VideoControls c = Present.of(controls());
            c.frameStep(1);
            boolean was = c.stepping();
            c.togglePlay();
            return List.of(was, c.stepping());
        }), "a step on its way, then none once it plays");
    }

    /**
     * A player made again mid-test (Windows: it ended early; forced here) takes the old picture down: a press finds the
     * new one ({@link #onViewer}), where the one found before said "not on screen" (CI run 53111371578).
     */
    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    void aPressAfterThePlayerIsMadeAgainReachesTheNewOne() throws Exception {
        playing();
        MediaPlayer first = FxWait.fx(this::p);
        FxWait.onFx(() -> GoodClipsPlay.Tries.forced(Present.of(first.getOnEndOfMedia()))); // ended far too early: made again
        FxWait.until("a new player plays", () -> p() != first && p().getStatus() == MediaPlayer.Status.PLAYING);
        person().press(picture());
        FxWait.until("the click on the new picture pauses it", () -> p() != first && p().getStatus() == MediaPlayer.Status.PAUSED);
    }

    /** Whether the bar now has a frame step on its way; none while no bar shows (a player made again). UI thread. */
    private boolean stepping() {
        VideoControls c = controls();
        return c != null && c.stepping();
    }

    /** The viewer's bar now, or null while none shows (a player made again). UI thread. */
    private @Nullable VideoControls controls() {
        return (VideoControls) ((javafx.scene.layout.BorderPane) Present.of(viewer).getScene().getRoot()).getBottom();
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers("media/VideoControls.java:position.position")
    void theSeekBarDraggedOrMovedWithTheArrowsMovesThroughTheVideo() throws Exception {
        playing();
        paused();
        Person pp = person();
        pp.keys(KeyCode.HOME);
        reaches(0, "the start");
        Slider bar = slider(I18n.t("video.position"));
        Person.reachable(bar);
        double width = FxWait.fx(bar::getWidth);
        pp.drag(Sliders.thumb(bar), width / 2, 0);
        double total = tenths(10);
        Waits.until("the thumb dragged half the bar: about halfway in", () -> {
            double now = p().getCurrentTime().toSeconds();
            return now > total * 0.4 && now < total * 0.7;
        }, () -> "at " + p().getCurrentTime().toSeconds() + " of " + total);
        pp.tabTo(slider(I18n.t("video.position")));
        double t = at();
        pp.keys(KeyCode.RIGHT);
        reaches(t + 5, "→ on the bar: five on");
        pp.keys(KeyCode.LEFT);
        reaches(t, "← on the bar: five back");
    }

    @TestTemplate
    @GoodClipsPlay(appTriesAgain = true)
    @Covers("media/VideoControls.java:volume")
    void theVolumeDraggedOrMovedWithTheArrowsChangesTheSoundAStepAtATime() throws Exception {
        playing();
        Person pp = person();
        Slider found = slider(I18n.t("video.volume"));
        Person.reachable(found);
        double width = FxWait.fx(found::getWidth);
        try {
            pp.drag(Sliders.thumb(found), -Sliders.fromStart(found), 0);
            assertEquals(0, FxWait.fx(() -> p().getVolume()), 1e-6, "dragged all the way left: silent");
            Slider volume = slider(I18n.t("video.volume"));
            pp.drag(Sliders.thumb(volume), width / 2, 0);
            double half = FxWait.fx(() -> p().getVolume());
            assertTrue(half > 0.25 && half < 0.85, "dragged half its length: about half the sound, not " + half);
            pp.tabTo(slider(I18n.t("video.volume")));
            pp.keys(KeyCode.RIGHT);
            assertEquals(half + 0.1, FxWait.fx(() -> p().getVolume()), 1e-6, "→ on it: a step louder, as ↑ is elsewhere");
            pp.keys(KeyCode.LEFT);
            assertEquals(half, FxWait.fx(() -> p().getVolume()), 1e-6, "← a step back");
            pp.keys(KeyCode.UP);
            assertEquals(half + 0.1, FxWait.fx(() -> p().getVolume()), 1e-6, "↑ on it: a step louder");
            pp.keys(KeyCode.DOWN);
            assertEquals(half, FxWait.fx(() -> p().getVolume()), 1e-6, "↓ a step quieter");
        } finally {
            FxWait.onFx(VideoControls::forgetWhatCarriesOver); // the next video starts at the volume last set: leave it whole
        }
    }

    @Test
    @Covers("media/VideoViewer.java:showPicture.bar")
    void aMovingPicturesViewerHasItsSaveButton() throws Exception {
        Path gif = dir.resolve("baile.gif");
        javax.imageio.ImageIO.write(new BufferedImage(64, 48, BufferedImage.TYPE_INT_RGB), "gif", gif.toFile());
        Stage v = FxWait.fx(() -> VideoViewer.show(Present.of(owner).stage, CompletableFuture.completedFuture(gif), "baile",
                saves::incrementAndGet, elsewhere::add));
        viewer = v;
        Button save = (Button) PersonWindow.control(FxWait.fx(() -> v.getScene().getRoot()), I18n.t("video.save"));
        Person.reachable(save);
        person().press(save);
        assertEquals(1, saves.get(), "the picture's own save");
    }

    @Test
    @Covers("media/VideoViewer.java:fail.video.openElsewhere")
    void whatCantBeShownOffersTheSystemsPlayer() throws Exception {
        Path broken = Files.write(dir.resolve("roto.gif"), "GIF89a no es un GIF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        Stage v = FxWait.fx(() -> VideoViewer.show(Present.of(owner).stage, CompletableFuture.completedFuture(broken), "roto", null, elsewhere::add));
        viewer = v;
        FxWait.until("the failure screen offers another app", () -> v.getScene().getRoot().lookup(".primary-button") != null);
        Button other = FxWait.fx(() -> (Button) v.getScene().getRoot().lookup(".primary-button"));
        assertEquals(I18n.t("video.openElsewhere"), FxWait.fx(other::getText));
        Person.reachable(other);
        person().press(other);
        FxWait.until("handed to the system's player", () -> elsewhere.size() == 1);
        assertEquals(broken, elsewhere.getFirst());
        assertFalse(FxWait.fx(v::isShowing), "and this one closes");
    }
}
