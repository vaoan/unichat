package app.unichat.ui.chats;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.OlderChats.Plan;
import app.unichat.service.OlderService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * "Load older chats", reached as a person does (the network's menu on the rail) and answered with the pointer: the risky
 * network's tick, Load and Cancel.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class OlderChatsPressUiTest {
    private final OlderService svc = new OlderService();
    private @Nullable PersonWindow w;

    @BeforeEach
    void open() throws Exception {
        svc.setAccounts(new Account(Network.INSTAGRAM.protocolId(), Network.INSTAGRAM, "Instagram", AccountStatus.CONNECTED, null));
        svc.plans(new Plan(Network.INSTAGRAM, -1, true, false, true, null));
        w = PersonWindow.open(svc, "");
        PersonWindow pw = w();
        Person.Opened menu = pw.person.opensByRightPress(ChatsPress.rail(pw, Network.INSTAGRAM.displayName()));
        menu.choose(I18n.t("olderChats.menu"));
        menu.closed();
        FxWait.until("the sheet shows", () -> pw.view.lookup(".older-chats-sheet") != null);
    }

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow w() {
        return app.unichat.Present.of(w);
    }

    private Button button(String style) throws InterruptedException {
        return (Button) w().find("the sheet's " + style, n -> n.getStyleClass().contains(style) && ChatsPress.inside(n, "older-chats-sheet"));
    }

    @Test
    @Covers({"chats/OlderChatsSheet.java:row.tick", "chats/OlderChatsSheet.java:open.go"})
    void theRiskyNetworksTickLetsLoadRunIt() throws Exception {
        Button go = button("primary-button");
        assertTrue(FxWait.fx(go::isDisabled), "nothing to load until the risky one is ticked");
        Node tick = w().find("the risk's tick", n -> n instanceof CheckBox && ChatsPress.inside(n, "older-chats-sheet"));
        Person.reachable(tick);
        w().person.press(tick);
        FxWait.until("Load can run", () -> !go.isDisabled());
        Person.reachable(go);
        w().person.press(go);
        FxWait.until("the core runs it", () -> !svc.loads().isEmpty());
        assertEquals(List.of(List.of(Network.INSTAGRAM)), svc.loads());
        FxWait.until("the sheet closes", () -> w().view.lookup(".older-chats-sheet") == null);
    }

    @Test
    @Covers("chats/OlderChatsSheet.java:open.cancel")
    void cancelLoadsNothing() throws Exception {
        Button cancel = button("secondary-button");
        Person.reachable(cancel);
        w().person.press(cancel);
        FxWait.until("the sheet closes", () -> w().view.lookup(".older-chats-sheet") == null);
        assertEquals(List.of(), svc.loads());
    }
}
