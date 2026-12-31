package app.unichat.ui.chats;

import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Node;
import javafx.scene.control.ListCell;
import javafx.scene.control.ToggleButton;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/** New chat, pressed as a person does: "+" opens it, a network's chip lists its contacts, a contact pressed opens its chat. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class NewChatPressUiTest {
    private @Nullable PersonWindow w;

    @BeforeEach
    void open() throws Exception {
        w = PersonWindow.open(new MockChatService(), PersonWindow.FAMILY);
    }

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow w() {
        return app.unichat.Present.of(w);
    }

    private static boolean paneShowing(PersonWindow pw) {
        Node n = pw.view.lookup(".new-chat-pane");
        return n != null && n.isVisible() && n.getScene() != null;
    }

    @Test
    @Covers({"chats/ChatListPane.java:chatList.newChat", "chats/NewChatPane.java:chips.b", "chats/NewChatPane.java:Cell.setOnMouseClicked"})
    void plusOpensNewChatANetworkListsItsContactsAndOneOpensItsChat() throws Exception {
        PersonWindow pw = w();
        Node plus = pw.control(I18n.t("chatList.newChat"));
        Person.reachable(plus);
        pw.person.press(plus);
        FxWait.until("new chat opens", () -> paneShowing(pw));
        Node whatsapp = pw.find("WhatsApp's chip", n -> n.getStyleClass().contains("new-chat-network") && n instanceof ToggleButton t
                && "WhatsApp".equals(t.getText()));
        Person.accessible(whatsapp);
        pw.person.press(whatsapp);
        FxWait.until("WhatsApp chosen", () -> ((ToggleButton) whatsapp).isSelected() || pw.view.lookupAll(".new-chat-network").stream()
                .anyMatch(n -> n instanceof ToggleButton t && t.isSelected() && "WhatsApp".equals(t.getText())));
        Node mom = pw.find("Mamá's row", n -> n instanceof ListCell<?> c && c.getItem() != null && ChatsPress.inside(n, "new-chat-list")
                && String.valueOf(n.queryAccessibleAttribute(AccessibleAttribute.TEXT)).startsWith("Mamá"));
        pw.person.press(mom);
        FxWait.until("Mamá's chat opens", () -> "!mom:demo".equals(pw.view.currentChatId()));
        FxWait.until("and new chat closes", () -> !paneShowing(pw));
    }
}
