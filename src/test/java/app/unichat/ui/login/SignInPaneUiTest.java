package app.unichat.ui.login;

import app.unichat.Present;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.Core;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.login.BridgeLogin;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.service.BotCommands;
import app.unichat.service.BotPlayer;
import app.unichat.service.BridgeDemo;
import app.unichat.service.FakeTelegramKeys;
import app.unichat.service.ScriptedBridgeSignIn;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.Theme;
import app.unichat.ui.settings.PageView;
import app.unichat.ui.settings.Squeezed;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Java window draws the core's sign-in: every screen, choice and text is the core's, and what the person does goes back. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SignInPaneUiTest {
    private static final String TOKEN = "MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB";
    private final FakeBrowserSignIn browser = new FakeBrowserSignIn();
    private final FakeTelegramKeys keys = new FakeTelegramKeys();
    private @Nullable SignInStage shown;

    @BeforeEach
    void fakes() {
        Core.use(browser); // no real browser is read
        Core.use(keys);
    }

    @AfterEach
    void close() throws InterruptedException {
        SignInStage s = shown;
        if (s != null) s.close();
    }

    private SignInStage open(app.unichat.service.ChatService svc, @Nullable Network n) throws InterruptedException {
        SignInStage s = SignInStage.open(svc, signIns -> signIns.start(n), 600);
        shown = s;
        return s;
    }

    @Test
    void thePickerAndBackAreTheCores() throws Exception {
        SignInStage s = open(new BridgeDemo(), null);
        s.until(SignIns.Screen.PICKER);
        SignIns.View v = s.signIns.view();
        String text = s.text();
        assertTrue(text.contains(v.title()) && text.contains(v.heading()) && text.contains(v.note()), text);
        for (SignIns.Choice c : v.choices()) {
            Node card = FxWait.fx(() -> s.choice(c.id()));
            assertNotNull(card, c.id());
            assertEquals(c.a11y(), FxWait.fx(card::getAccessibleText));
            assertEquals(!c.enabled(), FxWait.fx(card::isDisabled), c.id());
            assertTrue(text.contains(c.title()), c.title());
        }
        Button back = Present.of(FxWait.fx(() -> s.button(Present.of(v.back()))));
        FxWait.onFx(back::fire);
        FxWait.settled();
        assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "accounts"), s.sheet());
        assertEquals(1, s.ended.get(), "the window is told the sign-in is over");
    }

    @Test
    void eachControlHasItsNameAndIsReachedByKeyboard() throws Exception {
        SignInStage s = open(new BridgeDemo(), null);
        s.until(SignIns.Screen.PICKER);
        SignIns.View v = s.signIns.view();
        FxWait.onFx(() -> Present.of(s.button(Present.of(v.back()))).requestFocus());
        List<String> reached = new ArrayList<>();
        List<String> enabled = v.choices().stream().filter(SignIns.Choice::enabled).map(SignIns.Choice::id).toList();
        for (String _ : enabled) { // once a card
            s.key(KeyCode.TAB);
            reached.add(FxWait.fx(s::focusedChoice));
        }
        assertEquals(enabled, reached, "Tab reaches every card that can be pressed, in order");
        s.key(KeyCode.ENTER);
        assertEquals(Network.valueOf(enabled.getLast().substring("network:".length())), s.sheet().network(), "Enter chooses it");

        BridgeDemo phone = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", ""));
        bridge.starts.put("phone", new BridgeSignIn.Step("P", "user_input", "fi.mau.phone", "", List.of(new BridgeSignIn.Field("phone_number",
                "phone_number", "Phone number", "", null, false, null, List.of())), null, null, null));
        phone.signIn = bridge;
        s.close();
        SignInStage f = open(phone, Network.SIGNAL);
        f.until(SignIns.Screen.STEP);
        SignIns.Field field = f.signIns.view().fields().getFirst();
        TextField input = FxWait.fx(() -> (TextField) Present.of(f.pane().lookup("#field-phone_number")));
        assertEquals(field.label(), FxWait.fx(input::getAccessibleText));
        assertEquals(input, FxWait.fx(() -> f.scene().getFocusOwner()), "the form's first field has the focus");
        assertNotNull(FxWait.fx(() -> f.button(f.signIns.view().submit())), "and its button is there");
    }

    @Test
    void anEmbedOpensTheWindowsOwnSignIn() throws Exception {
        BotPlayer svc = new BotPlayer(Network.DISCORD);
        SignInStage s = open(svc, Network.DISCORD);
        s.until(SignIns.Screen.DISCORD);
        FxWait.until("the window's own sign-in offered", () -> FxWait.fx(() -> s.choice("here") != null && !Present.of(s.choice("here")).isDisabled()));
        s.press("here");
        SignIns.Embed discord = new SignIns.Embed(SignIns.Embed.Mode.TOKEN, Network.DISCORD, null);
        assertEquals(List.of(discord), unasked(s.embeds), "the window opens its own");
        FxWait.onFx(s.pane()::refresh); // drawn again, nothing pressed
        assertEquals(1, s.embeds.size(), "opened once for one press");
        s.press("here"); // its window closed without signing in: asked again
        assertEquals(List.of(discord, discord), unasked(s.embeds));
        assertTrue(s.signIns.seen(new SignIns.Seen("https://discord.com/channels/@me", List.of(), TOKEN)), "the core has what it needs: the site closes");
        FxWait.until("the token sent", () -> svc.sent().equals(List.of(BotCommands.discordToken(Network.DISCORD, TOKEN))));
    }

    private static List<SignIns.Embed> unasked(List<SignIns.Embed> opened) {
        return opened.stream().map(e -> e.asked(0)).toList();
    }

    /**
     * Another choice pressed while the site is asked for (the person's Firefox session, whose send fails, so the same
     * choices come back with the site still asked for) never opens the site again.
     */
    @Test
    void anotherChoiceNeverOpensTheSiteAgain() throws Exception {
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "default",
                new app.unichat.api.SessionCookies(Network.INSTAGRAM, Map.of("sessionid", "made-up", "csrftoken", "t"))));
        BotPlayer svc = new BotPlayer(Network.INSTAGRAM);
        svc.sendFails = true;
        SignInStage s = open(svc, Network.INSTAGRAM);
        s.until(SignIns.Screen.COOKIES);
        FxWait.until("the window's own sign-in offered", () -> FxWait.fx(() -> s.choice("here") != null && !Present.of(s.choice("here")).isDisabled()));
        s.press("here");
        assertEquals(1, s.embeds.size(), "the site opened");
        FxWait.until("the session offered", () -> FxWait.fx(() -> s.choice("session:0") != null && !Present.of(s.choice("session:0")).isDisabled()));
        s.press("session:0");
        FxWait.until("the send's failure said", () -> !s.signIns.view().status().isEmpty() && s.signIns.view().embed() != null);
        FxWait.settled();
        assertEquals(1, s.embeds.size(), "another choice pressed: the site isn't opened again");
    }

    /** A redraw keeps "More options" open, keeps what is shown (read once), and keeps the focus on its Copy button. */
    @Test
    void aRedrawKeepsWhatThePersonOpenedAndFocused() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", "Pair with a code"), new BridgeSignIn.Flow("odd", "Odd", "Another way"));
        bridge.starts.put("phone", ScriptedBridgeSignIn.step("display_and_wait", "fi.mau.code", List.of(),
                new BridgeSignIn.Display("code", "ABCD-1234", null, true), null));
        svc.signIn = bridge;
        SignInStage s = open(svc, Network.WHATSAPP);
        s.until(SignIns.Screen.FLOWS);
        Button more = FxWait.fx(() -> Present.of(s.button(I18n.t("login.pane.moreOptions"))));
        FxWait.onFx(more::fire);
        FxWait.onFx(s.pane()::refresh); // drawn again, nothing pressed
        assertTrue(FxWait.fx(() -> Present.of(s.choice("flow:odd")).getParent().isVisible()), "more options stay open");
        s.press("flow:phone");
        s.until(SignIns.Screen.STEP);
        FxWait.until("the code", () -> FxWait.fx(() -> s.button(I18n.t("common.copy")) != null));
        Node code = FxWait.fx(() -> Present.of(s.pane().lookup(".login-code")));
        Button copy = FxWait.fx(() -> Present.of(s.button(I18n.t("common.copy"))));
        FxWait.onFx(copy::requestFocus);
        FxWait.onFx(s.pane()::refresh);
        assertSame(code, FxWait.fx(() -> s.pane().lookup(".login-code")), "what is shown is kept, not made again");
        assertEquals(copy, FxWait.fx(() -> s.scene().getFocusOwner()), "the focus stays on Copy");
    }

    /** Changes heard together are drawn once: the core's view is asked for once for the lot, and tests can wait for it. */
    @Test
    void changesHeardTogetherAreDrawnOnce() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        SignInStage s = open(svc, null);
        s.until(SignIns.Screen.PICKER);
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<Runnable> heard = new java.util.concurrent.atomic.AtomicReference<>();
        SignIns real = s.signIns;
        SignIns counting = new SignIns() {
            @Override
            public View view() {
                asked.incrementAndGet();
                return real.view();
            }

            @Override public void start(@Nullable Network n) { real.start(n); }
            @Override public void choose(String choiceId) { real.choose(choiceId); }
            @Override public void submit(Map<String, String> values) { real.submit(values); }
            @Override public void useCookieFile(java.nio.file.Path file) { real.useCookieFile(file); }
            @Override public boolean seen(Seen seen) { return real.seen(seen); }
            @Override public void back() { real.back(); }
            @Override public void canEmbedSites(boolean yes) { real.canEmbedSites(yes); }
            @Override public void onChanged(@Nullable Runnable l) { if (l != null) heard.set(l); }
            @Override public void set(String itemId, String value) { real.set(itemId, value); }
            @Override public java.util.concurrent.CompletableFuture<String> press(String itemId, String option) { return real.press(itemId, option); }
        };
        javafx.stage.Stage[] stage = new javafx.stage.Stage[1];
        FxWait.onFx(() -> {
            stage[0] = new javafx.stage.Stage();
            stage[0].setOpacity(0);
            stage[0].setScene(new javafx.scene.Scene(new SignInPane(counting, chat -> { }, embed -> { }, () -> { }), 400, 400));
            stage[0].show();
        });
        try {
            FxWait.until("heard", () -> heard.get() != null);
            FxWait.settled();
            asked.set(0);
            Runnable l = Present.of(heard.get());
            FxWait.onFx(() -> { // in one FX turn: the redraw can't run between them
                l.run();
                l.run();
                l.run();
            });
            FxWait.settled();
            assertEquals(1, asked.get(), "one redraw for three changes");
        } finally {
            FxWait.onFx(stage[0]::close);
        }
    }

    @Test
    void telegramsKeysAreTheNetworksPagesControls() throws Exception {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", "Pair with a code"), new BridgeSignIn.Flow("qr", "QR", "Scan a QR"));
        svc.signIn = bridge;
        app.unichat.api.LocalBridges before = Core.localBridges();
        Core.use(app.unichat.api.LocalBridges.NONE);
        try {
            SignInStage s = open(svc, Network.TELEGRAM);
            s.until(SignIns.Screen.TELEGRAM_KEYS);
            PageView items = FxWait.fx(() -> (PageView) Present.of(s.pane().lookup(".settings-page")));
            List<String> ids = FxWait.fx(() -> items.lookupAll("*").stream().map(n -> n.getProperties().get(PageView.ITEM))
                    .filter(java.util.Objects::nonNull).map(String::valueOf).distinct().toList());
            assertTrue(ids.containsAll(List.of("telegram.id", "telegram.hash", "telegram.save")), ids.toString());
            PasswordField hash = FxWait.fx(() -> (PasswordField) Present.of(item(items, "telegram.hash")));
            assertEquals("", FxWait.fx(hash::getText), "the hash is never drawn");
            TextField id = FxWait.fx(() -> (TextField) Present.of(item(items, "telegram.id")));
            FxWait.onFx(() -> {
                id.requestFocus();
                id.setText("1234567");
            });
            FxWait.settled();
            assertEquals(id, FxWait.fx(() -> s.scene().getFocusOwner()), "typing keeps its field");
            FxWait.onFx(() -> hash.setText("0123456789abcdef0123456789abcdef"));
            FxWait.settled();
            FxWait.onFx(() -> ((Button) Present.of(item(items, "telegram.save"))).fire());
            s.until(SignIns.Screen.FLOWS);
            assertEquals("1234567", keys.apiId());
        } finally {
            Core.use(before);
        }
    }

    private static @Nullable Node item(Node page, String id) {
        for (Node n : page.lookupAll("*")) if (id.equals(n.getProperties().get(PageView.ITEM))) return n;
        return null;
    }

    @Test
    void theTechnicalChatOpensTheBotChat() throws Exception {
        BotPlayer svc = new BotPlayer(Network.SIGNAL);
        SignInStage s = open(svc, Network.SIGNAL);
        s.until(SignIns.Screen.BOT_CHAT);
        s.press("technicalChat");
        assertEquals(List.of(svc.bot()), s.chats, "the bot's chat opens in the window");
        assertEquals(svc.bot(), s.place().chatId(), "and in the core's place");
    }

    @Test
    void itFitsAt160PercentText() throws Exception {
        String scale = Settings.get().getString("ui.fontScale");
        List<String> bad = new ArrayList<>();
        try {
            Settings.get().setFontScale(1.6);
            SignInStage picker = open(new BridgeDemo(), null);
            FxWait.onFx(Theme::applyAll);
            picker.until(SignIns.Screen.PICKER);
            bad.addAll(FxWait.fx(() -> Squeezed.under(picker.scene().getRoot(), "picker @1.6")));
            picker.close();

            BridgeDemo svc = new BridgeDemo();
            ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
            bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", "Pair with a code"), new BridgeSignIn.Flow("qr", "QR", "Scan a QR"));
            svc.signIn = bridge;
            SignInStage flows = open(svc, Network.WHATSAPP);
            FxWait.onFx(Theme::applyAll);
            flows.until(SignIns.Screen.FLOWS);
            bad.addAll(FxWait.fx(() -> Squeezed.under(flows.scene().getRoot(), "flows @1.6")));
            for (SignIns.Choice c : flows.signIns.view().choices()) {
                assertTrue(FxWait.fx(() -> flows.pane().lookupAll(".label").stream()
                        .anyMatch(n -> c.title().equals(((Label) n).getText()))), c.title());
            }
        } finally {
            Settings.get().set("ui.fontScale", scale);
            FxWait.onFx(Theme::applyAll);
        }
        assertTrue(bad.isEmpty(), "cut or squeezed:\n" + String.join("\n", bad));
    }

    /** Signing in through a bridge of the local server: what the pane says when the bridge's login is gone once prepared. */
    @Test
    void aBridgeWhoseLoginIsGoneOncePreparedSaysSo() throws Exception {
        LostBridge svc = new LostBridge();
        try {
            SignInStage s = open(svc, Network.WHATSAPP);
            s.until(SignIns.Screen.FAILED);
            assertTrue(s.text().contains(I18n.t("login.pane.failed", "WhatsApp")), s.text());
        } finally {
            svc.stop();
        }
    }

    /** A local server whose bridge has a login until it's prepared, and none after (it stopped, it moved). */
    private static final class LostBridge extends BridgeDemo {
        private volatile boolean prepared;

        @Override
        public @Nullable BridgeLogin bridgeLogin(Network n) {
            return prepared ? null : new BridgeLogin("http://127.0.0.1:9/_matrix/provision", "t", "@yo:localhost");
        }

        @Override
        public void prepareBridge(Network n) {
            prepared = true;
        }
    }

    /**
     * Its window hidden after its core went (a window alone whose link closed) lets go quietly: letting go of the core's
     * news threw out of the hiding, and what the window does as it closes was cut short.
     */
    @Test
    void hiddenAfterItsCoreWentItLetsGoQuietly() throws Exception {
        SignInStage s = open(new BridgeDemo(), null);
        s.until(SignIns.Screen.PICKER);
        SignIns real = s.signIns;
        SignIns gone = (SignIns) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[] {SignIns.class}, (proxy, method, args) -> {
                    if (method.getName().equals("onChanged") && args[0] == null) {
                        throw new java.io.IOException("closed"); // as a closed link's proxy answers
                    }
                    try {
                        return method.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        javafx.stage.Stage stage = FxWait.fx(() -> {
            javafx.stage.Stage st = new javafx.stage.Stage();
            st.setOpacity(0);
            st.setScene(new javafx.scene.Scene(new SignInPane(gone, chat -> { }, embed -> { }, () -> { }), 400, 400));
            st.show();
            return st;
        });
        FxWait.settled();
        List<Throwable> thrown = new java.util.concurrent.CopyOnWriteArrayList<>();
        FxWait.onFx(() -> { // a listener's throw goes to the FX thread's handler, not out of close
            Thread fx = Thread.currentThread();
            Thread.UncaughtExceptionHandler before = fx.getUncaughtExceptionHandler();
            fx.setUncaughtExceptionHandler((t, e) -> thrown.add(e));
            try {
                stage.close();
            } finally {
                fx.setUncaughtExceptionHandler(before);
            }
        });
        assertFalse(FxWait.fx(stage::isShowing), "closed all the same");
        assertEquals(List.of(), thrown, "letting go of a core gone throws nothing");
    }
}
