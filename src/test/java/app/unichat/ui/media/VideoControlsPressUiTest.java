package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.StackPane;
import javafx.scene.media.MediaPlayer;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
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
    private @Nullable Stage owner;
    private @Nullable Stage viewer;
    private @Nullable Person person;
    private final AtomicInteger saves = new AtomicInteger();
    private final List<Path> elsewhere = new CopyOnWriteArrayList<>();

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        FxWait.onFx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            // The viewer opens centred on it at 80 %: high enough that the speed menu, under its button, fits the
            // headless screen (1000 x 1000; a window past its edge throws on the UI thread).
            s.setScene(new Scene(new StackPane(), 1000, 600));
            s.setX(0);
            s.setY(0);
            s.show();
            owner = s;
        });
        person = new Person();
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(person).close();
        } finally {
            FxWait.onFx(() -> {
                if (viewer != null) viewer.close();
                Present.of(owner).close();
            });
            OwnPlayers.letGo(dir); // Windows: no player still holds a file JUnit deletes
        }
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

    /** The viewer playing the clip, its player returned. */
    private MediaPlayer playing() throws java.io.IOException, InterruptedException {
        Path clip = clip();
        Stage v = FxWait.fx(() -> VideoViewer.show(Present.of(owner), CompletableFuture.completedFuture(clip), "clip",
                saves::incrementAndGet, elsewhere::add));
        viewer = v;
        FxWait.until("the video plays", () -> v.getProperties().get(VideoViewer.PLAYER) instanceof MediaPlayer p
                && p.getStatus() == MediaPlayer.Status.PLAYING && p.getTotalDuration().toSeconds() > SECONDS - 1);
        FxWait.settled();
        return Present.of((MediaPlayer) FxWait.fx(() -> v.getProperties().get(VideoViewer.PLAYER)));
    }

    private Button button(String text) throws InterruptedException {
        Stage v = Present.of(viewer);
        return FxWait.fx(() -> v.getScene().getRoot().lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> text.equals(b.getAccessibleText()) || text.equals(b.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + text)));
    }

    /** Pressed as a person does, after checking it says what it is and the keyboard can reach it. */
    private void press(String text) throws InterruptedException {
        Button b = button(text);
        Person.reachable(b);
        Present.of(person).press(b);
    }

    private static double at(MediaPlayer p) throws InterruptedException {
        return FxWait.fx(() -> p.getCurrentTime().toSeconds());
    }

    private static void reaches(MediaPlayer p, double seconds, String what) throws InterruptedException {
        Waits.until(what + " (at " + seconds + " s)", () -> Math.abs(p.getCurrentTime().toSeconds() - seconds) < 0.4,
                () -> "at " + p.getCurrentTime().toSeconds() + " of " + p.getTotalDuration().toSeconds() + ", " + p.getStatus());
    }

    /** Where {@code tenths} of the clip are, by its length as the player says it. */
    private static double tenths(MediaPlayer p, int tenths) throws InterruptedException {
        return FxWait.fx(() -> p.getTotalDuration().toSeconds() * tenths / 10);
    }

    /** The play/pause button: the first of the bar's, whatever it says now. */
    private Button toggle() {
        return (Button) Present.of(viewer).getScene().getRoot().lookupAll(".button").stream()
                .filter(n -> n instanceof Button b && List.of(I18n.t("video.play"), I18n.t("video.pause"), I18n.t("video.replay"))
                        .contains(b.getAccessibleText())).findFirst().orElseThrow();
    }

    private boolean toggleSays(String text) {
        return text.equals(toggle().getAccessibleText());
    }

    private void paused(MediaPlayer p) throws InterruptedException {
        press(I18n.t("video.pause"));
        FxWait.until("paused", () -> p.getStatus() == MediaPlayer.Status.PAUSED);
    }

    @Test
    @Covers({"media/VideoControls.java:video.pause", "media/VideoControls.java:video.back10", "media/VideoControls.java:video.forward10",
            "media/VideoControls.java:view.setOnMouseClicked"})
    void playPauseAndTheTenSecondJumps() throws Exception {
        MediaPlayer p = playing();
        paused(p);
        press(I18n.t("video.play"));
        FxWait.until("plays again", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
        paused(p);
        double t = at(p);
        press(I18n.t("video.forward10"));
        reaches(p, t + 10, "ten seconds on");
        press(I18n.t("video.back10"));
        reaches(p, t, "ten seconds back");
        Node picture = FxWait.fx(() -> Present.of(viewer).getScene().getRoot().lookupAll("*").stream()
                .filter(javafx.scene.media.MediaView.class::isInstance).findFirst().orElseThrow());
        Present.of(person).press(picture);
        FxWait.until("a click on the picture plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
        Present.of(person).press(picture);
        FxWait.until("and pauses", () -> p.getStatus() == MediaPlayer.Status.PAUSED);
    }

    @Test
    @Covers({"media/VideoControls.java:video.mute", "media/VideoControls.java:video.repeat", "media/VideoControls.java:video.onTop",
            "media/VideoControls.java:video.fullScreen"})
    void theTogglesTurnOnAndOff() throws Exception {
        MediaPlayer p = playing();
        Stage v = Present.of(viewer);
        press(I18n.t("video.mute"));
        assertTrue(FxWait.fx(p::isMute), "muted");
        press(I18n.t("video.unmute"));
        assertFalse(FxWait.fx(p::isMute), "and back");
        press(I18n.t("video.repeat"));
        assertEquals(MediaPlayer.INDEFINITE, (int) FxWait.fx(p::getCycleCount), "repeats");
        press(I18n.t("video.repeatOff"));
        assertEquals(1, (int) FxWait.fx(p::getCycleCount), "once");
        press(I18n.t("video.onTop"));
        assertTrue(FxWait.fx(v::isAlwaysOnTop), "on top");
        press(I18n.t("video.onTopOff"));
        assertFalse(FxWait.fx(v::isAlwaysOnTop), "not on top");
        press(I18n.t("video.fullScreen"));
        FxWait.until("full screen", v::isFullScreen);
        press(I18n.t("video.exitFullScreen"));
        FxWait.until("a window again", () -> !v.isFullScreen());
    }

    @Test
    @Covers({"media/VideoControls.java:video.save", "media/VideoControls.java:video.openElsewhere", "media/VideoControls.java:video.saveFrame"})
    void saveOpenElsewhereAndSaveTheFrame() throws Exception {
        MediaPlayer p = playing();
        press(I18n.t("video.save"));
        assertEquals(1, saves.get(), "the video's own save");
        press(I18n.t("video.openElsewhere"));
        FxWait.until("handed to the system's player", () -> elsewhere.size() == 1);
        assertEquals(dir.resolve("clip.mp4"), elsewhere.getFirst());
        press(I18n.t("video.saveFrame"));
        assertEquals(MediaPlayer.Status.PAUSED, FxWait.fx(p::getStatus), "paused on the frame to save");
        // The headless platform has no file dialog: reaching it is the button's doing (the dialog is the system's).
        List<Throwable> thrown = Present.of(person).takeErrors();
        assertTrue(thrown.stream().allMatch(e -> e instanceof UnsupportedOperationException), "only the missing dialog: " + thrown);
    }

    @Test
    @Covers({"media/VideoControls.java:speed", "media/VideoControls.java:item"})
    void theSpeedMenuStaysOpenWhileThePointerGoesToItAndSetsTheSpeed() throws Exception {
        MediaPlayer p = playing();
        Node speed = FxWait.fx(() -> Present.of(viewer).getScene().getRoot().lookup(".video-speed"));
        Person.reachable(speed);
        Person pp = Present.of(person);
        try {
            Person.Opened menu = pp.opens(speed).staysWhilePointerLeaves();
            assertEquals(java.util.Arrays.stream(VideoControls.RATES).mapToObj(VideoControls::rateLabel).toList(), FxWait.fx(menu::texts));
            menu.choose(VideoControls.rateLabel(1.5));
            menu.closed();
            assertEquals(1.5, FxWait.fx(p::getRate), 1e-6, "the speed chosen");
            pp.opens(speed).dismiss();
            assertEquals(1.5, FxWait.fx(p::getRate), 1e-6, "Esc chose nothing");
        } finally {
            Person.Opened back = pp.opens(speed);
            back.choose(VideoControls.rateLabel(1)); // the next video starts at the speed last chosen: leave it at 1×
            back.closed();
        }
    }

    @Test
    @Covers({"media/VideoControls.java:video.replay", "key:TO_END", "key:TO_START"})
    void atTheEndWatchAgainPlaysItFromTheStart() throws Exception {
        MediaPlayer p = playing();
        Person pp = Present.of(person);
        pp.keys(KeyCode.END);
        FxWait.until("watch again shows at the end", () -> Present.of(viewer).getScene().getRoot().lookup(".video-replay") != null);
        Button replay = FxWait.fx(() -> (Button) Present.of(viewer).getScene().getRoot().lookup(".video-replay"));
        Person.accessible(replay);
        pp.press(replay);
        Waits.until("plays from the start, and its button says so", () -> p.getStatus() == MediaPlayer.Status.PLAYING
                && Present.of(viewer).getScene().getRoot().lookup(".video-replay") == null && toggleSays(I18n.t("video.pause")),
                () -> p.getStatus() + ", the toggle says " + toggle().getAccessibleText());
        paused(p);
        pp.keys(KeyCode.DIGIT5);
        reaches(p, tenths(p, 5), "halfway");
        pp.keys(KeyCode.HOME);
        reaches(p, 0, "Home: the start");
    }

    @Test
    @Covers({"key:PLAY_PAUSE", "key:SEEK_0", "key:SEEK_10", "key:SEEK_20", "key:SEEK_30", "key:SEEK_40", "key:SEEK_50",
            "key:SEEK_60", "key:SEEK_70", "key:SEEK_80", "key:SEEK_90", "key:SEEK_BACK", "key:SEEK_FORWARD", "key:SKIP_BACK",
            "key:SKIP_FORWARD"})
    void theKeysPauseAndMoveThroughIt() throws Exception {
        MediaPlayer p = playing();
        Person pp = Present.of(person);
        pp.keys(KeyCode.K);
        FxWait.until("K pauses", () -> p.getStatus() == MediaPlayer.Status.PAUSED);
        KeyCode[] digits = {KeyCode.DIGIT0, KeyCode.DIGIT1, KeyCode.DIGIT2, KeyCode.DIGIT3, KeyCode.DIGIT4, KeyCode.DIGIT5,
                KeyCode.DIGIT6, KeyCode.DIGIT7, KeyCode.DIGIT8, KeyCode.DIGIT9};
        for (int tenths = 9; tenths >= 0; tenths--) {
            pp.keys(digits[tenths]);
            reaches(p, tenths(p, tenths), tenths + ": that many tenths in");
        }
        pp.keys(KeyCode.DIGIT3);
        double three = tenths(p, 3);
        reaches(p, three, "3");
        pp.keys(KeyCode.RIGHT);
        reaches(p, three + 5, "→ five on");
        pp.keys(KeyCode.LEFT);
        reaches(p, three, "← five back");
        pp.keys(KeyCode.L);
        reaches(p, three + 10, "L ten on");
        pp.keys(KeyCode.J);
        reaches(p, three, "J ten back");
        pp.keys(KeyCode.K);
        FxWait.until("K plays", () -> p.getStatus() == MediaPlayer.Status.PLAYING);
    }

    @Test
    @Covers({"key:MUTE", "key:LOUDER", "key:QUIETER", "key:FASTER", "key:SLOWER", "key:FRAME_NEXT", "key:FRAME_PREVIOUS"})
    void theKeysChangeTheSoundTheSpeedAndStepFrames() throws Exception {
        MediaPlayer p = playing();
        Person pp = Present.of(person);
        pp.keys(KeyCode.M);
        assertTrue(FxWait.fx(p::isMute), "M mutes");
        pp.keys(KeyCode.M);
        assertFalse(FxWait.fx(p::isMute), "and back");
        double volume = FxWait.fx(p::getVolume);
        pp.keys(KeyCode.DOWN);
        assertEquals(volume - 0.1, FxWait.fx(p::getVolume), 1e-6, "↓ quieter");
        pp.keys(KeyCode.UP);
        assertEquals(volume, FxWait.fx(p::getVolume), 1e-6, "↑ louder");
        double rate = FxWait.fx(p::getRate);
        pp.keys(KeyCode.SHIFT, KeyCode.PERIOD);
        assertEquals(VideoControls.nextRate(rate, 1), FxWait.fx(p::getRate), 1e-6, "> faster");
        pp.keys(KeyCode.SHIFT, KeyCode.COMMA);
        assertEquals(rate, FxWait.fx(p::getRate), 1e-6, "< slower (and the next video starts at it again)");
        pp.keys(KeyCode.DIGIT5);
        reaches(p, tenths(p, 5), "halfway");
        double t = at(p);
        pp.keys(KeyCode.PERIOD);
        Waits.until(". pauses one frame on", () -> p.getStatus() == MediaPlayer.Status.PAUSED && p.getCurrentTime().toSeconds() > t,
                () -> "from " + t + " to " + p.getCurrentTime().toSeconds() + ", " + p.getStatus());
        double next = at(p);
        pp.keys(KeyCode.COMMA);
        Waits.until(", one frame back", () -> p.getCurrentTime().toSeconds() < next, () -> "from " + next + " to " + p.getCurrentTime().toSeconds());
    }

    @Test
    @Covers("media/VideoViewer.java:video.openElsewhere")
    void whatCantBeShownOffersTheSystemsPlayer() throws Exception {
        Path broken = Files.write(dir.resolve("roto.gif"), "GIF89a no es un GIF".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        Stage v = FxWait.fx(() -> VideoViewer.show(Present.of(owner), CompletableFuture.completedFuture(broken), "roto", null, elsewhere::add));
        viewer = v;
        FxWait.until("the failure screen offers another app", () -> v.getScene().getRoot().lookup(".primary-button") != null);
        Button other = FxWait.fx(() -> (Button) v.getScene().getRoot().lookup(".primary-button"));
        assertEquals(I18n.t("video.openElsewhere"), FxWait.fx(other::getText));
        Person.reachable(other);
        Present.of(person).press(other);
        FxWait.until("handed to the system's player", () -> elsewhere.size() == 1);
        assertEquals(broken, elsewhere.getFirst());
        assertFalse(FxWait.fx(v::isShowing), "and this one closes");
    }
}
