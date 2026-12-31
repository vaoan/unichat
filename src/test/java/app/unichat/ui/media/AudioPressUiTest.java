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
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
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
    private @Nullable Stage stage;
    private @Nullable Person person;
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
        FxWait.onFx(() -> {
            AudioPlayback a = new AudioPlayback(source, toasts::add);
            a.setVolume(0);
            playback = a;
            AudioBar b = new AudioBar(a, opened::add);
            AudioControls c = new AudioControls(a, () -> note, () -> a.toggle(note, chat));
            bar = b;
            controls = c;
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(new VBox(20, b, c), 600, 300));
            s.setX(0);
            s.setY(100);
            s.show();
            stage = s;
        });
        FxWait.settled();
        person = new Person();
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(person).close();
        } finally {
            FxWait.onFx(() -> {
                Present.of(playback).stop();
                Present.of(stage).close();
            });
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
        Person p = Present.of(person);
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
}
