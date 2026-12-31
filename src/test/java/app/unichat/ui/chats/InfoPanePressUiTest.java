package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chat's info panel, pressed as a person does: its round actions, its photo, the options' "Done" and its ✕. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class InfoPanePressUiTest {
    private static final String MOM = "!mom:demo";

    private final MockChatService svc = new MockChatService();
    private @Nullable PersonWindow w;

    @BeforeEach
    void open() throws Exception {
        Present.of(svc.chat(MOM)).setAvatarUrl("mxc://demo/mama.png");
        w = PersonWindow.open(svc, MOM);
        PersonWindow pw = w();
        FxWait.onFx(pw.view::toggleInfo); // how it's opened is the chat header's (its own test)
        FxWait.until("the info panel shows", () -> infoShowing(pw));
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            for (Window v : List.copyOf(Window.getWindows())) {
                if (v.getScene() != null && v.getScene().getRoot().getStyleClass().contains("media-viewer")) v.hide();
            }
        });
        if (w != null) w.close();
    }

    private PersonWindow w() {
        return Present.of(w);
    }

    private static boolean infoShowing(PersonWindow pw) {
        return pw.view.lookupAll("*").stream().anyMatch(n -> n instanceof InfoPane i && i.isVisible() && i.getScene() != null
                && i.localToScene(i.getBoundsInLocal()).getWidth() > 0 && i.isManaged());
    }

    private Node action(String label) throws InterruptedException {
        return w().find("the info action " + label, n -> n.getStyleClass().contains("info-action") && n instanceof Button b && label.equals(b.getAccessibleText()));
    }

    @Test
    @Covers("chats/InfoPane.java:b")
    void anActionPressedDoesWhatItSaysAndTicksItself() throws Exception {
        boolean muted = Present.of(svc.chat(MOM)).muted();
        Node mute = action(I18n.t(muted ? "chatMenu.unmute" : "chatMenu.mute"));
        Person.reachable(mute);
        w().person.press(mute);
        FxWait.until("the core muted it", () -> Present.of(svc.chat(MOM)).muted() != muted);
        Node again = action(I18n.t(muted ? "chatMenu.mute" : "chatMenu.unmute"));
        assertTrue(FxWait.fx(() -> again.getStyleClass().contains("active") != muted), "ticked while on");
    }

    @Test
    @Covers("chats/ChatOptions.java:chatOptions.done")
    void theOptionsActionOpensTheChatsOptionsAndDoneClosesThem() throws Exception {
        Node options = w().find("the options action", n -> n.getStyleClass().contains("info-action")
                && n instanceof Button b && b.getAccessibleText() != null && ChatsPress.inside(n, "info-pane") && isOptions(b));
        w().person.press(options);
        Node done = w().find("Done", n -> n instanceof Button b && I18n.t("chatOptions.done").equals(b.getText()) && ChatsPress.inside(n, "chat-options"));
        Person.reachable(done);
        w().person.press(done);
        FxWait.until("the options closed", () -> !ChatsPress.overlayOpen(w()));
    }

    /** The options' action is the one whose picture is the gear (the core names it so: any other name draws a gear too). */
    private static boolean isOptions(Button b) {
        return b.getGraphic() != null && b.getGraphic().lookupAll("*").stream().anyMatch(n -> n instanceof javafx.scene.shape.SVGPath p
                && app.unichat.ui.Icons.SETTINGS.equals(p.getContent()));
    }

    @Test
    @Covers("chats/InfoPane.java:a.setOnMouseClicked")
    void thePhotoPressedOpensLarge() throws Exception {
        Node avatar = w().find(".avatar-enlargeable");
        Person.reachable(avatar);
        w().person.press(avatar);
        String title = Present.of(svc.chat(MOM)).title();
        FxWait.until("the photo's viewer opens", () -> viewer(title).isPresent());
    }

    @Test
    @Covers("chats/InfoPane.java:info.close")
    void theCrossClosesThePanel() throws Exception {
        Node x = w().control(I18n.t("info.close"));
        Person.reachable(x);
        w().person.press(x);
        FxWait.until("the panel closed", () -> !infoShowing(w()));
        assertFalse(ChatsPress.overlayOpen(w()));
    }

    private static Optional<Window> viewer(String title) {
        return Window.getWindows().stream().filter(v -> v instanceof Stage s && v.isShowing() && title.equals(s.getTitle()) && v.getScene() != null
                && v.getScene().getRoot().getStyleClass().contains("media-viewer")).findFirst();
    }
}
