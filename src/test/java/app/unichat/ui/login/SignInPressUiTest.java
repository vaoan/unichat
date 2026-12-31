package app.unichat.ui.login;

import app.unichat.Present;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.Core;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.service.BotPlayer;
import app.unichat.service.BridgeDemo;
import app.unichat.service.FakeTelegramKeys;
import app.unichat.service.ScriptedBridgeSignIn;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.Clipboard;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Adding an account, pressed as a person does: each control of the core's sign-in tells the core, or does the window's part. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SignInPressUiTest {
    private final FakeBrowserSignIn browser = new FakeBrowserSignIn();
    private final FakeTelegramKeys keys = new FakeTelegramKeys();
    private @Nullable SignInStage shown;
    private @Nullable Person person;

    @BeforeEach
    void fakes() {
        Core.use(browser); // no real browser is read
        Core.use(keys);
    }

    @AfterEach
    void close() throws InterruptedException {
        try {
            if (person != null) person.close();
        } finally {
            if (shown != null) shown.close();
        }
    }

    private SignInStage open(app.unichat.service.ChatService svc, @Nullable Network n) throws InterruptedException {
        SignInStage s = SignInStage.open(svc, signIns -> signIns.start(n), 600);
        shown = s;
        if (person == null) person = new Person();
        return s;
    }

    private Person p() { return Present.of(person); }

    private static Node choice(SignInStage s, String id) throws InterruptedException {
        FxWait.until(id + " offered", () -> FxWait.fx(() -> s.choice(id) != null && !Present.of(s.choice(id)).isDisabled()));
        return Present.of(FxWait.fx(() -> s.choice(id)));
    }

    @Test
    @Covers("login/SignInPane.java:head.b")
    void backLeavesTheSignInForTheAccounts() throws Exception {
        SignInStage s = open(new BridgeDemo(), null);
        s.until(SignIns.Screen.PICKER);
        Button back = Present.of(FxWait.fx(() -> s.button(Present.of(s.signIns.view().back()))));
        Person.reachable(back);
        p().press(back);
        assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "accounts"), s.sheet());
        assertEquals(1, s.ended.get(), "the window is told the sign-in is over");
    }

    @Test
    @Covers("login/SignInParts.java:card.card.setOnMouseClicked")
    void aNetworksCardPressedStartsItsSignIn() throws Exception {
        SignInStage s = open(new BridgeDemo(), null);
        s.until(SignIns.Screen.PICKER);
        SignIns.Choice first = s.signIns.view().choices().stream().filter(SignIns.Choice::enabled).findFirst().orElseThrow();
        Node card = choice(s, first.id());
        Person.reachable(card);
        p().press(card);
        assertEquals(Network.valueOf(first.id().substring("network:".length())), s.sheet().network(), "its network's sign-in");
    }

    @Test
    @Covers("login/SignInParts.java:choice.b")
    void aChoicesButtonPressedIsTheCoresChoice() throws Exception {
        BotPlayer svc = new BotPlayer(Network.SIGNAL);
        SignInStage s = open(svc, Network.SIGNAL);
        s.until(SignIns.Screen.BOT_CHAT);
        Node chat = choice(s, "technicalChat");
        assertInstanceOf(Button.class, chat, "drawn as a button");
        Person.reachable(chat);
        p().press(chat);
        assertEquals(List.of(svc.bot()), s.chats, "the bot's chat opens in the window");
    }

    @Test
    @Covers("login/SignInPane.java:head.b#2")
    void aFormsButtonSendsWhatWasTyped() throws Exception {
        BridgeDemo phone = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", ""));
        bridge.starts.put("phone", new BridgeSignIn.Step("P", "user_input", "fi.mau.code", "", List.of(new BridgeSignIn.Field("2fa_code",
                "code", "Code", "", null, false, null, List.of())), null, null, null));
        phone.signIn = bridge;
        SignInStage s = open(phone, Network.SIGNAL);
        s.until(SignIns.Screen.STEP);
        Node input = FxWait.fx(() -> Present.of(s.pane().lookup("#field-code")));
        p().press(input);
        p().type("123456");
        Button send = Present.of(FxWait.fx(() -> s.button(s.signIns.view().submit())));
        Person.reachable(send);
        p().press(send);
        FxWait.until("the bridge got it", () -> !bridge.submitted().isEmpty());
        assertEquals(List.of(Map.of("code", "123456")), bridge.submitted());
    }

    @Test
    @Covers({"login/SignInParts.java:choices.toggle", "login/SignInParts.java:shown.copy"})
    void moreOptionsOpenAndCloseAndACodeIsCopied() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", "Pair with a code"), new BridgeSignIn.Flow("odd", "Odd", "Another way"));
        bridge.starts.put("phone", ScriptedBridgeSignIn.step("display_and_wait", "fi.mau.code", List.of(),
                new BridgeSignIn.Display("code", "ABCD-1234", null, true), null));
        svc.signIn = bridge;
        SignInStage s = open(svc, Network.WHATSAPP);
        s.until(SignIns.Screen.FLOWS);
        Button more = Present.of(FxWait.fx(() -> s.button(I18n.t("login.pane.moreOptions"))));
        Person.reachable(more);
        Node odd = FxWait.fx(() -> Present.of(s.choice("flow:odd")));
        assertFalse(FxWait.fx(() -> odd.getParent().isVisible()), "closed at first");
        p().press(more);
        assertTrue(FxWait.fx(() -> odd.getParent().isVisible()), "more options open");
        assertEquals(I18n.t("login.pane.fewerOptions"), FxWait.fx(more::getText));
        p().press(more);
        assertFalse(FxWait.fx(() -> odd.getParent().isVisible()), "and close");

        p().press(choice(s, "flow:phone"));
        s.until(SignIns.Screen.STEP);
        FxWait.until("the code", () -> FxWait.fx(() -> s.button(I18n.t("common.copy")) != null));
        Button copy = Present.of(FxWait.fx(() -> s.button(I18n.t("common.copy"))));
        Person.reachable(copy);
        FxWait.onFx(() -> Clipboard.getSystemClipboard().clear());
        p().press(copy);
        assertEquals("ABCD-1234", FxWait.fx(() -> Clipboard.getSystemClipboard().getString()));
    }

    @Test
    @Covers("login/LoginWebView.java:openWindow.common.cancel")
    void theSitesCancelClosesItAndSaysSo() throws Exception {
        SignInStage.toolkit();
        AtomicInteger cancelled = new AtomicInteger();
        Stage owner = FxWait.fx(() -> {
            Stage o = new Stage();
            o.setOpacity(0);
            o.setScene(new Scene(new StackPane(), 600, 800));
            o.setX(0);
            o.setY(100);
            o.show();
            SignIns.Embed blank = new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, null, 0, "about:blank", "UA", "", 60_000);
            LoginWebView.open(o, blank, seen -> false, cancelled::incrementAndGet);
            return o;
        });
        try {
            person = new Person();
            FxWait.until("the site's window", LoginWebView::isOpen);
            FxWait.settled();
            Node cancel = FxWait.fx(() -> Window.getWindows().stream().filter(w -> w instanceof Stage st && st != owner && st.isShowing())
                    .flatMap(w -> w.getScene().getRoot().lookupAll(".button").stream())
                    .filter(n -> n instanceof Button b && I18n.t("common.cancel").equals(b.getText())).findFirst().orElseThrow());
            Person.reachable(cancel);
            p().press(cancel);
            FxWait.until("closed", () -> !LoginWebView.isOpen());
            assertEquals(1, cancelled.get(), "the sign-in is told it was cancelled");
        } finally {
            FxWait.onFx(owner::close);
        }
    }
}
