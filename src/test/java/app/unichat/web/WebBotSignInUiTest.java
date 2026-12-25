package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.SignIns;
import app.unichat.model.Message;
import app.unichat.model.Network;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static app.unichat.web.WebSignInUiTest.windowId;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window through a sign-in in the bridge bot's chat: the core reads the bot, the page draws what it says. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebBotSignInUiTest {
    private static final String BOT = "!bot-signal:demo";
    private final MockChatService svc = new MockChatService();

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    private SignIns signIns(WebPage p) throws java.io.IOException, InterruptedException {
        return WindowViews.of(svc).signIns(windowId(p));
    }

    @Test
    void aBotChatSignInShowsItsQrTakesAnswersAndEnds() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            signIns(p).start(null);
            p.waitFor("document.querySelector(\"#sign-in .choice[data-id='network:SIGNAL']\") !== null");
            p.click("#sign-in .choice[data-id='network:SIGNAL']");
            p.waitFor("document.querySelector('#sign-in img.qr')?.complete === true");
            assertEquals(I18n.t("login.wizard.qrA11y", "Signal"), p.eval("document.querySelector('#sign-in img.qr').alt"));
            String said = I18n.t("login.wizard.bridgeSays", "Scan the QR code with the Signal mobile app to log in.");
            p.waitFor("document.querySelector('#sign-in [role=status]')?.textContent === " + quoted(said));
            assertEquals(I18n.t("login.wizard.technicalChat"), p.text("#sign-in .choice[data-id=technicalChat] .title"));
            p.waitFor("document.querySelector('#sign-in[data-screen=DONE]') !== null"); // the demo's phone scans it
            assertTrue(String.valueOf(p.text("#sign-in .lines")).contains(I18n.t("login.wizard.loggedInAs") + " demo_signal"));
            p.click("#sign-in .choice[data-id=another]");
            p.waitFor("document.querySelector('#sign-in[data-screen=PICKER]') !== null");
        }
    }

    @Test
    void leavingABotSignInCancelsIt() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            java.util.concurrent.CompletableFuture<Void> cancelled = new java.util.concurrent.CompletableFuture<>();
            svc.addListener(new app.unichat.service.ChatService.Listener() {
                @Override public void messagesChanged(String chatId) {
                    if (svc.messages(BOT).stream().map(Message::body).anyMatch("Login cancelled."::equals)) cancelled.complete(null);
                }
            });
            signIns(p).start(Network.SIGNAL);
            p.waitFor("document.querySelector('#sign-in[data-screen=BOT_CHAT]') !== null");
            p.click("#sign-in button.back");
            p.waitFor("document.querySelector('#sign-in[data-screen=PICKER]') !== null");
            cancelled.get(); // the bot hears the login was cancelled
        }
    }

    @Test
    void aCookieNetworkSignsInWithASessionFoundOrACookieFile(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        String secret = "s3cr3t-session-value";
        app.unichat.api.SessionCookies cookies = new app.unichat.api.SessionCookies(Network.INSTAGRAM, java.util.Map.of("sessionid", secret, "csrftoken", "tok-9"));
        app.unichat.login.FakeBrowserSignIn browser = new app.unichat.login.FakeBrowserSignIn();
        app.unichat.api.BrowserSession session = new app.unichat.api.BrowserSession("Firefox", "default", cookies);
        browser.sessions = java.util.List.of(session);
        browser.cookieTxt = app.unichat.api.CookieTxtResult.ok(cookies);
        browser.installed = java.nio.file.Path.of("chrome");
        browser.chromeAnswer = cookies.values();
        browser.letChromeAnswer();
        app.unichat.api.BrowserSignIn before = app.unichat.api.Core.browserSignIn();
        app.unichat.api.Core.use(browser);
        String sent = I18n.t("login.wizard.sessionSent");
        app.unichat.service.BotPlayer player = new app.unichat.service.BotPlayer(Network.INSTAGRAM); // a bot that answers nothing
        try (CoreAlone core = CoreAlone.start(player); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            SignIns signIns = WindowViews.of(player).signIns(windowId(p));
            app.unichat.api.WindowState place = WindowStates.shared().of(windowId(p));

            signIns.start(Network.INSTAGRAM);
            p.waitFor("document.querySelector(\"#sign-in .choice[data-id='session:0']\") !== null");
            assertEquals(app.unichat.service.SignInTexts.sessionLabel("Instagram", session), p.text("#sign-in .choice[data-id='session:0'] .title"));
            assertFalse(String.valueOf(p.eval("document.body.innerHTML")).contains(secret), "no cookie value on the page");
            p.click("#sign-in .choice[data-id='session:0']");
            p.waitFor("document.querySelector('#sign-in .heading')?.textContent === " + quoted(sent));
            assertEquals(1, botHeard(player, secret));

            place.closeSheet();
            signIns.start(Network.INSTAGRAM);
            p.waitFor("document.querySelector('#sign-in .choice.file input[type=file]') !== null");
            java.nio.file.Path file = java.nio.file.Files.writeString(dir.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
            p.setFiles("#sign-in .choice.file input[type=file]", java.util.List.of(file));
            p.waitFor("document.querySelector('#sign-in .heading')?.textContent === " + quoted(sent));
            assertEquals(2, botHeard(player, secret));
            assertFalse(java.nio.file.Files.exists(browser.readFiles().getLast()), "the upload is gone");

            place.closeSheet();
            signIns.start(Network.INSTAGRAM);
            p.waitFor("document.querySelector('#sign-in .choice[data-id=chrome]') !== null");
            p.click("#sign-in .choice[data-id=chrome]");
            p.waitFor("document.querySelector('#sign-in .heading')?.textContent === " + quoted(sent));
            assertEquals(3, botHeard(player, secret));

            place.closeSheet();
            signIns.start(Network.INSTAGRAM);
            p.waitFor("document.querySelector('#sign-in .choice[data-id=paste]') !== null");
            p.click("#sign-in .choice[data-id=paste]");
            p.waitFor("document.getElementById('field-answer') !== null");
        } finally {
            app.unichat.api.Core.use(before);
            WindowViews.forget(player);
        }
    }

    @Test
    void discordSignsInThroughChromeAndItsTokenGoesAsTheBotsCommand() throws Exception {
        String token = "MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB";
        app.unichat.login.FakeBrowserSignIn browser = new app.unichat.login.FakeBrowserSignIn();
        browser.installed = java.nio.file.Path.of("chrome");
        browser.chromeAnswer = java.util.Map.of("token", token);
        browser.letChromeAnswer();
        app.unichat.api.BrowserSignIn before = app.unichat.api.Core.browserSignIn();
        app.unichat.api.Core.use(browser);
        app.unichat.service.BotPlayer player = new app.unichat.service.BotPlayer(Network.DISCORD);
        try (CoreAlone core = CoreAlone.start(player); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            SignIns signIns = WindowViews.of(player).signIns(windowId(p));
            signIns.start(Network.DISCORD);
            p.waitFor("document.querySelector(\"#sign-in[data-screen=DISCORD] .choice[data-id=chrome]\") !== null");
            assertEquals(I18n.t("login.discord.connect"), p.text("#sign-in .heading"));
            p.click("#sign-in .choice[data-id=chrome]");
            p.waitFor("document.querySelector('#sign-in .heading')?.textContent === " + quoted(I18n.t("login.wizard.sessionSent")));
            assertEquals(java.util.List.of(app.unichat.service.BotCommands.discordToken(Network.DISCORD, token)), player.sent());
            assertFalse(String.valueOf(p.eval("document.documentElement.outerHTML")).contains(token), "the token is nowhere in the page");
        } finally {
            app.unichat.api.Core.use(before);
            WindowViews.forget(player);
        }
    }

    /** How many times the bot got the cookies holding {@code value}. */
    private static long botHeard(app.unichat.service.BotPlayer bot, String value) {
        return bot.sent().stream().filter(m -> m.contains(value)).count();
    }
}
