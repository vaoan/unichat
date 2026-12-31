package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MediaSource;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonStage;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.Waits;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Slider;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A voice note's play button and the bar on top that follows it, pressed as a person does. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AudioPressUiTest {
    @TempDir
    Path dir;
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final List<Chat> opened = new CopyOnWriteArrayList<>();
    private @Nullable AudioPlayback playback;
    private @Nullable PersonStage stage;
    private @Nullable AudioBar bar;
    private @Nullable AudioControls controls;
    private final Message note = audio();
    private final Chat chat = chat();

    private static Chat chat() {
        Chat c = new Chat("!c");
        c.setTitle("Familia");
        return c;
    }

    private static Message audio() {
        Message m = new Message("$nota", "!c", "@ana:s", "Ana", false, Instant.EPOCH);
        m.setType(MessageType.AUDIO);
        m.setMediaUrl("mxc://s/nota");
        return m;
    }

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        Path file = dir.resolve("nota.ogg");
        try (InputStream in = AudioPressUiTest.class.getResourceAsStream("/app/unichat/demo/voice-note.ogg")) {
            Files.copy(Present.of(in), file);
        }
        MediaSource source = (url, w, h) -> CompletableFuture.completedFuture(file);
        VBox root = FxWait.fx(() -> {
            AudioPlayback a = new AudioPlayback(source, toasts::add);
            a.setVolume(0);
            playback = a;
            AudioBar b = new AudioBar(a, opened::add);
            AudioControls c = new AudioControls(a, () -> note, () -> a.toggle(note, chat));
            bar = b;
            controls = c;
            return new VBox(20, b, c);
        });
        stage = PersonStage.show(root, 600, 300);
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(stage).close();
        } finally {
            FxWait.onFx(() -> Present.of(playback).stop());
            OwnPlayers.letGo(dir); // Windows: no player still holds a file JUnit deletes
        }
    }

    private AudioPlayback.@Nullable State state() throws InterruptedException {
        return FxWait.fx(() -> Present.of(playback).isCurrent(note) ? Present.of(playback).state() : null);
    }

    private void until(AudioPlayback.State st) {
        FxWait.until("the note is " + st + " (or a toast says why not: " + toasts + ")",
                () -> !toasts.isEmpty() || (Present.of(playback).isCurrent(note) && Present.of(playback).state() == st));
        assertEquals(List.of(), toasts);
    }

    @Test
    @Covers({"media/AudioControls.java:AudioControls.audio.play", "media/AudioBar.java:who", "media/AudioBar.java:AudioBar.audioBar.close"})
    void theNotesButtonPlaysItAndTheBarOnTopFollowsGoesToItsChatAndCloses() throws Exception {
        Person p = Present.of(stage).person;
        Button play = FxWait.fx(() -> (Button) Present.of(controls).lookup(".audio-toggle"));
        Person.reachable(play);
        assertFalse(FxWait.fx(() -> Present.of(bar).isVisible()), "no bar before anything plays");
        p.press(play);
        until(AudioPlayback.State.PLAYING);
        FxWait.until("the bar shows what plays", () -> Present.of(bar).isVisible());
        p.press(play);
        until(AudioPlayback.State.PAUSED);

        Button barToggle = FxWait.fx(() -> (Button) Present.of(bar).lookup(".audio-toggle"));
        Person.reachable(barToggle);
        p.press(barToggle);
        until(AudioPlayback.State.PLAYING);

        Hyperlink who = FxWait.fx(() -> (Hyperlink) Present.of(bar).lookup(".audio-who"));
        Person.reachable(who);
        assertEquals(I18n.t("audioBar.goToChat", "Ana · Familia"), FxWait.fx(who::getAccessibleText));
        p.press(who);
        assertEquals(List.of(chat), opened, "its chat opens");

        Node close = FxWait.fx(() -> Present.of(bar).getChildrenUnmodifiable().getLast());
        assertEquals(I18n.t("audioBar.close"), FxWait.fx(close::getAccessibleText));
        Person.reachable(close);
        p.press(close);
        FxWait.until("stopped: nothing plays", () -> Present.of(playback).current() == null);
        assertTrue(FxWait.fx(() -> !Present.of(bar).isVisible()), "the bar goes");
        assertNull(state());
    }

    @Test
    @Covers("media/AudioControls.java:position")
    void theNotesBarDraggedOrMovedWithTheArrowsMovesThroughIt() throws Exception {
        Person p = Present.of(stage).person;
        AudioPlayback a = Present.of(playback);
        Button play = FxWait.fx(() -> (Button) Present.of(controls).lookup(".audio-toggle"));
        p.press(play);
        until(AudioPlayback.State.PLAYING);
        p.press(play);
        until(AudioPlayback.State.PAUSED);
        FxWait.until("its length is known", () -> a.duration() > 1);
        double total = FxWait.fx(a::duration);
        Slider position = (Slider) PersonWindow.control(Present.of(controls), I18n.t("audio.position"));
        Person.reachable(position);
        double width = FxWait.fx(position::getWidth);
        Node thumb = Sliders.thumb(position);
        p.drag(thumb, -Sliders.fromStart(position), 0);
        Waits.until("dragged all the way left: the start", () -> a.position() < 0.2, () -> "at " + a.position() + " of " + total);
        p.drag(thumb, width / 2, 0);
        Waits.until("dragged half the bar: about halfway in", () -> a.position() > total * 0.3 && a.position() < total * 0.8,
                () -> "at " + a.position() + " of " + total + ", the bar at " + position.getValue());
        p.tabTo(position);
        double at = FxWait.fx(a::position);
        p.keys(KeyCode.RIGHT);
        Waits.until("→ a step on", () -> a.position() > at + total * 0.02, () -> "from " + at + " to " + a.position());
        double on = FxWait.fx(a::position);
        p.keys(KeyCode.LEFT);
        Waits.until("← a step back", () -> a.position() < on - total * 0.02, () -> "from " + on + " to " + a.position());
    }
}
