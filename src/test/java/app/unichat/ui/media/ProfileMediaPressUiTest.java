package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.support.Opening;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.chats.InfoPane;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The profile's media pressed as a person does: its tabs, a tile's click and menu, a row's "go to the message", a file. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ProfileMediaPressUiTest {
    private static final String CHAT = PersonWindow.FAMILY;

    @TempDir
    Path dir;
    private final MockChatService svc = new MockChatService();
    private final AtomicReference<@Nullable Message> jumped = new AtomicReference<>();
    private @Nullable InfoPane pane;
    private @Nullable Person person;
    private final Opening.Opener before = Opening.opener();
    private final CompletableFuture<Path> openedFile = new CompletableFuture<>();
    private @Nullable List<Window> windowsBefore;

    @BeforeEach
    void open() throws Exception {
        PersonWindow.toolkit();
        svc.noAutoReplies();
        svc.setMediaHidden(CHAT, false).get(); // the test data folder is the whole run's: start from a known state
        Path doc = Files.writeString(dir.resolve("acta.txt"), "el acta de la reunión");
        var _ = svc.sendFile(CHAT, doc, null, app.unichat.service.SendAs.DOCUMENT, p -> { });
        Opening.openWith(openedFile::complete);
        windowsBefore = FxWait.fx(() -> List.copyOf(Window.getWindows()));
        pane = FxWait.fx(() -> {
            InfoPane p = app.unichat.ui.chats.InfoPanes.of(svc, "profile", t -> { });
            p.setAudio(new AudioPlayback(svc, t -> { }));
            p.setOnJump(jumped::set);
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(p, 360, 880));
            stage.setX(0);
            stage.setY(60);
            stage.show();
            p.show(Present.of(svc.chat(CHAT)));
            return p;
        });
        FxWait.until("the photos' tiles", () -> Present.of(pane).lookup(".media-thumb-tile") != null);
        FxWait.settled();
        person = new Person();
    }

    @AfterEach
    void close() throws Exception {
        try {
            Present.of(person).close();
        } finally {
            Opening.openWith(before);
            FxWait.onFx(() -> List.copyOf(Window.getWindows()).stream().filter(w -> !Present.of(windowsBefore).contains(w)).forEach(Window::hide));
            svc.stop();
        }
    }

    private ToggleButton tab(String shelf) throws InterruptedException {
        String name = I18n.t("info.shelf." + shelf, "").split(" \\(")[0];
        return FxWait.fx(() -> Present.of(pane).lookupAll(".media-tab").stream().map(n -> (ToggleButton) n)
                .filter(t -> t.getAccessibleText().startsWith(name)).findFirst().orElseThrow(() -> new AssertionError("no tab " + name)));
    }

    private Button goToMessage() throws InterruptedException {
        return FxWait.fx(() -> Present.of(pane).lookupAll(".button").stream().map(n -> (Button) n)
                .filter(b -> I18n.t("info.goToMessage").equals(b.getAccessibleText())).findFirst().orElseThrow());
    }

    @Test
    @Covers({"media/ProfileMedia.java:tab.b", "media/ProfileMedia.java:withJump.info.goToMessage"})
    void theTabsShowEachKindAndARowGoesToItsMessage() throws Exception {
        Person p = Present.of(person);
        ToggleButton audios = tab("AUDIOS");
        Person.reachable(audios);
        p.press(audios);
        assertTrue(FxWait.fx(audios::isSelected), "the tab chosen");
        FxWait.until("the audios' own players", () -> Present.of(pane).lookup(".profile-audio .audio-controls") != null);
        p.press(audios);
        assertTrue(FxWait.fx(audios::isSelected), "pressed again it stays chosen");
        Button go = goToMessage();
        Person.reachable(go);
        p.press(go);
        assertEquals(MessageType.AUDIO, Present.of(jumped.get()).type(), "the voice note's message");
        ToggleButton photos = tab("PHOTOS");
        p.press(photos);
        FxWait.until("the photos again", () -> Present.of(pane).lookup(".media-thumb-tile") != null && !audios.isSelected());
    }

    @Test
    @Covers({"media/ProfileMedia.java:goesToItsMessage.tile.setOnContextMenuRequested", "media/ProfileMedia.java:goesToItsMessage.info.goToMessage"})
    void aTilesMenuStaysWhileThePointerGoesToItAndGoesToTheMessage() throws Exception {
        Person p = Present.of(person);
        Node tile = FxWait.fx(() -> Present.of(pane).lookup(".media-thumb-tile"));
        Person.reachable(tile);
        p.opensByRightPress(tile).staysWhilePointerLeaves().dismiss();
        assertNull(jumped.get(), "Esc went nowhere");
        Person.Opened menu = p.opensByRightPress(tile).staysWhilePointerLeaves();
        assertEquals(List.of(I18n.t("info.goToMessage")), FxWait.fx(menu::texts));
        menu.choose(I18n.t("info.goToMessage"));
        menu.closed();
        assertEquals(MessageType.IMAGE, Present.of(jumped.get()).type(), "the photo's message");
    }

    @Test
    @Covers("media/ProfileMedia.java:file.b")
    void aFilesButtonOpensItWithTheSystemsApp() throws Exception {
        Person p = Present.of(person);
        p.press(tab("FILES"));
        Button file = FxWait.fx(() -> (Button) Present.of(pane).lookup(".profile-file"));
        Person.reachable(file);
        p.press(file);
        assertEquals(dir.resolve("acta.txt"), openedFile.get(), "the file, to the system's app");
    }
}
