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
}
