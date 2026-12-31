package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.settings.SettingsWindow;
import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rail, pressed as a person does: its places and networks show their lists, a network's menu stays as the pointer goes to it. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class RailPressUiTest {
    private @Nullable PersonWindow w;

    @BeforeEach
    void open() throws Exception {
        w = PersonWindow.open(new MockChatService(), PersonWindow.FAMILY);
    }

    @AfterEach
    void close() throws Exception {
        try {
            if (w != null) w.close();
        } finally {
            FxWait.onFx(() -> {
                javafx.stage.Stage s = SettingsWindow.current();
                if (s != null) s.close();
            });
        }
    }

    private PersonWindow w() {
        return app.unichat.Present.of(w);
    }

    @Test
    @Covers({"chats/Rail.java:draw.place", "chats/Rail.java:draw.place#2", "chats/Rail.java:draw.network"})
    void eachPlaceAndNetworkPressedShowsItsList() throws Exception {
        PersonWindow pw = w();
        Node archived = ChatsPress.rail(pw, I18n.t("rail.archived"));
        Person.reachable(archived);
        pw.person.press(archived);
        FxWait.until("the archived show", () -> ChatsPress.place(pw).view() == WindowState.View.ARCHIVED);
        Node folders = ChatsPress.rail(pw, I18n.t("rail.folders"));
        pw.person.press(folders);
        FxWait.until("the folders show", () -> ChatsPress.place(pw).view() == WindowState.View.FOLDERS);
        Node telegram = ChatsPress.rail(pw, Network.TELEGRAM.displayName());
        Person.reachable(telegram);
        pw.person.press(telegram);
        FxWait.until("Telegram's chats show", () -> ChatsPress.place(pw).network() == Network.TELEGRAM);
        Node inbox = ChatsPress.rail(pw, I18n.t("rail.inbox"));
        pw.person.press(inbox);
        FxWait.until("every network's inbox", () -> ChatsPress.place(pw).view() == WindowState.View.INBOX && ChatsPress.place(pw).network() == null);
    }

    /** The rail's own button whose words are the core's {@code label}: reached by keys and pointer, said to a screen reader. */
    private static Node own(PersonWindow pw, String label) throws InterruptedException {
        Node b = ChatsPress.rail(pw, label);
        Person.reachable(b);
        Person.accessible(b);
        return b;
    }

    @Test
    @Covers({"chats/Rail.java:Rail.addAccount", "chats/Rail.java:Rail.settings"})
    void thePlusOpensAjustesOnTheAccountsAndTheGearOpensAjustes() throws Exception {
        PersonWindow pw = w();
        pw.person.press(own(pw, I18n.t("rail.addAccounts")));
        FxWait.until("Ajustes on the accounts", () -> app.unichat.service.pages.Book.ACCOUNTS.equals(SettingsWindow.currentPage()));
        FxWait.onFx(() -> Present.of(SettingsWindow.current()).close());
        FxWait.until("Ajustes closed", () -> SettingsWindow.current() == null);
        pw.person.press(own(pw, I18n.t("rail.settings")));
        FxWait.until("Ajustes opens", () -> SettingsWindow.current() != null);
    }

    @Test
    @Covers("chats/Rail.java:show.b.setOnContextMenuRequested")
    void aNetworksMenuStaysWhileThePointerGoesToIt() throws Exception {
        PersonWindow pw = w();
        Node whatsapp = ChatsPress.rail(pw, Network.WHATSAPP.displayName());
        Person.Opened menu = pw.person.opensByRightPress(whatsapp).staysWhilePointerLeaves();
        assertTrue(FxWait.fx(menu::texts).contains(I18n.t("rail.addAnother", Network.WHATSAPP.displayName())), String.valueOf(FxWait.fx(menu::texts)));
        menu.dismiss();
        assertEquals(WindowState.View.INBOX, ChatsPress.place(pw).view(), "nothing chosen, nothing moved");
    }

    /** A network with two accounts (the demo's WhatsApp) shows "All · one · the other": a chip shows one account's chats. */
    @Test
    @Covers("chats/ChatListPane.java:drawAccounts.b")
    void anAccountsChipShowsThatAccountsChats() throws Exception {
        PersonWindow pw = w();
        pw.person.press(ChatsPress.rail(pw, Network.WHATSAPP.displayName()));
        FxWait.until("WhatsApp's chats show", () -> ChatsPress.place(pw).network() == Network.WHATSAPP);
        Node second = pw.find("an account's chip", n -> n.getStyleClass().contains("account-chip") && n instanceof ToggleButton t
                && !I18n.t("chatList.allAccounts").equals(t.getText()));
        Person.accessible(second);
        assertFalse(FxWait.fx(((ToggleButton) second)::isSelected), "all of them at first");
        pw.person.press(second);
        FxWait.until("one account's chats", () -> ChatsPress.place(pw).accountId() != null);
        Node all = pw.find("all accounts' chip", n -> n.getStyleClass().contains("account-chip") && n instanceof ToggleButton t
                && I18n.t("chatList.allAccounts").equals(t.getText()));
        pw.person.press(all);
        FxWait.until("every account's again", () -> ChatsPress.place(pw).accountId() == null);
    }
}
