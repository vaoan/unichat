package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSession;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.Core;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.ScriptedBridgeSignIn;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static app.unichat.service.ScriptedBridgeSignIn.complete;
import static app.unichat.service.ScriptedBridgeSignIn.step;
import static app.unichat.web.WebSignInUiTest.windowId;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window through a bridge's own sign-in: it draws each step the core runs, and says what the person did. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebBridgeSignInUiTest {
    private static final BridgeSignIn.Flow QR = new BridgeSignIn.Flow("qr", "QR", "");
    private static final BridgeSignIn.Flow PHONE = new BridgeSignIn.Flow("phone", "Phone", "");
    private static final BridgeSignIn.Field PHONE_FIELD = new BridgeSignIn.Field("phone_number", "phone_number", "Phone", "", null, false, null, List.of());
    private static final BridgeSignIn.Step CODE = step("display_and_wait", "fi.mau.code", List.of(), new BridgeSignIn.Display("code", "ABCD-1234", null, true), null);
    private static final String SECRET = "s3cr3t-session-value";

    private final BridgeDemo svc = new BridgeDemo();
    private final ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
    private final BrowserSignIn before = Core.browserSignIn();

    WebBridgeSignInUiTest() {
        svc.signIn = bridge;
    }

    @AfterEach
    void clean() {
        Core.use(before);
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    private SignIns signIns(WebPage p) throws java.io.IOException, InterruptedException {
        return WindowViews.of(svc).signIns(windowId(p));
    }

    @Test
    void aBridgesOwnSignInGoesStepByStep() throws Exception {
        bridge.flows = List.of(QR, PHONE);
        bridge.starts.put("qr", step("display_and_wait", "fi.mau.qr", List.of(), new BridgeSignIn.Display("qr", "2@abc", null, true), null));
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        bridge.afterSubmit.add(CODE);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            SignIns signIns = signIns(p);
            signIns.start(Network.WHATSAPP);
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === 2");
            p.click("#sign-in .choice[data-id='flow:qr']");
            p.waitFor("document.querySelector('#sign-in svg.qr') !== null");
            SignIns.Shown qr = java.util.Objects.requireNonNull(signIns.view().shown());
            int size = java.util.Objects.requireNonNull(qr.qr()).size();
            assertEquals("0 0 " + size + " " + size, p.eval("document.querySelector('#sign-in svg.qr').getAttribute('viewBox')"));
            assertEquals(qr.a11y(), p.eval("document.querySelector('#sign-in svg.qr').getAttribute('aria-label')"));
            assertEquals(I18n.t("login.pane.waitingPhone"), p.text("#sign-in [role=status]"));
            bridge.release(complete());
            p.waitFor("document.querySelector('#sign-in[data-screen=DONE]') !== null");
            p.click("#sign-in .choice[data-id=done]");
            p.waitFor("document.querySelector('#toast')?.textContent === " + quoted(I18n.t("login.wizard.connected", "WhatsApp")));
            String window = windowId(p);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "accounts"), WindowStates.shared().of(window).place().sheet());
            assertEquals(List.of(Network.WHATSAPP), svc.finished());

            signIns.start(Network.WHATSAPP);
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === 2");
            p.click("#sign-in .choice[data-id='flow:phone']");
            p.waitFor("document.getElementById('field-phone_number') !== null");
            p.type("#field-phone_number", "300");
            p.key("Enter");
            p.waitFor("document.getElementById('problem')?.textContent === " + quoted(I18n.t("login.pane.phoneFormat")));
            assertEquals("field-phone_number", p.eval("document.activeElement.id"));
            assertEquals("true", p.eval("document.getElementById('field-phone_number').getAttribute('aria-invalid')"));
            assertEquals("300", p.eval("document.getElementById('field-phone_number').value"), "what was typed stays, as in the Java window");
            var _ = p.eval("document.getElementById('field-phone_number').value = ''"); // the person corrects it
            p.type("#field-phone_number", "+57 300 123 4567");
            p.key("Enter");
            p.waitFor("document.querySelector('#sign-in .shown .code')?.textContent === 'ABCD-1234'");
            assertEquals(I18n.t("common.copy"), p.text("#sign-in .shown button.copy"));
            assertEquals(List.of(Map.of("phone_number", "+573001234567")), bridge.submitted());
        }
    }

    /** A next step asking for a field of the same id starts empty: what was typed was the step before's. */
    @Test
    void aNextStepsFieldStartsEmptyEvenUnderTheSameId() throws Exception {
        bridge.flows = List.of(QR, PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        bridge.afterSubmit.add(step("user_input", "fi.mau.phone.again", List.of(PHONE_FIELD), null, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            signIns(p).start(Network.WHATSAPP);
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === 2");
            p.click("#sign-in .choice[data-id='flow:phone']");
            p.waitFor("document.getElementById('field-phone_number') !== null");
            p.type("#field-phone_number", "+57 300 123 4567");
            p.key("Enter");
            p.waitFor("document.querySelector('#sign-in .step')?.textContent === " + quoted(I18n.t("login.pane.step", 2)));
            assertEquals("", p.eval("document.getElementById('field-phone_number').value"));
        }
    }

    @Test
    void aCookieStepOffersSessionsAndAFile(@TempDir Path dir) throws Exception {
        FakeBrowserSignIn browser = new FakeBrowserSignIn();
        SessionCookies cookies = new SessionCookies(Network.INSTAGRAM, Map.of("sessionid", SECRET));
        browser.sessions = List.of(new BrowserSession("Firefox", "default", cookies), new BrowserSession("Chrome", "", cookies));
        browser.cookieTxt = CookieTxtResult.ok(cookies);
        Core.use(browser);
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams("https://www.instagram.com/", null, List.of(new BridgeSignIn.CookieField(
                "sessionid", true, List.of(new BridgeSignIn.Source("cookie", "sessionid", "instagram.com")))), null, null);
        bridge.flows = List.of(new BridgeSignIn.Flow("cookies", "Cookies", ""));
        bridge.starts.put("cookies", step("cookies", "fi.mau.cookies", List.of(), null, params));
        bridge.afterSubmit.add(complete());
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            signIns(p).start(Network.INSTAGRAM);
            p.waitFor("document.querySelectorAll(\"#sign-in .choice[data-id^='session:']\").length === 2");
            assertFalse(String.valueOf(p.eval("document.body.innerHTML")).contains(SECRET), "no cookie value reaches the page");
            Path file = Files.writeString(dir.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
            p.setFiles("#sign-in .choice.file input[type=file]", List.of(file));
            p.waitFor("document.querySelector('#sign-in[data-screen=DONE]') !== null");
            assertEquals(List.of(Map.of("sessionid", SECRET)), bridge.submitted());
            Path uploaded = browser.readFiles().getFirst();
            assertNotEquals(file, uploaded, "the page's file went up to the core");
            assertFalse(Files.exists(uploaded), "and is gone once read");
            assertTrue(Files.exists(file));
        }
    }

    @Test
    void aBridgesWordsAreTextAndAnUnknownStepOffersTheBotChat() throws Exception {
        String markup = "<img src=x onerror=\"window.bad=1\">";
        String longer = "x".repeat(3000);
        bridge.flows = List.of(QR, new BridgeSignIn.Flow("odd", markup, markup));
        bridge.starts.put("odd", new BridgeSignIn.Step("login-1", "webauthn", "fi.mau.odd", longer, List.of(), null, null, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            signIns(p).start(Network.WHATSAPP);
            p.waitFor("document.querySelector('#sign-in button.more') !== null");
            p.click("#sign-in button.more");
            p.waitFor("document.querySelector(\"#sign-in .choice[data-id='flow:odd']\") !== null");
            assertEquals(markup, p.text("#sign-in .choice[data-id='flow:odd'] .title"));
            assertEquals("0", p.eval("String(document.querySelectorAll('#sign-in img').length)"));
            p.click("#sign-in .choice[data-id='flow:odd']");
            p.waitFor("document.querySelector('#sign-in .choice[data-id=botChat]') !== null");
            assertEquals(longer, p.text("#sign-in .lines li"));
            assertEquals("undefined", p.eval("typeof window.bad"));
            settled(p);
        }
    }

    @Test
    void aReloadFindsTheSameStep() throws Exception {
        bridge.flows = List.of(PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(PHONE_FIELD), null, null));
        bridge.afterSubmit.add(CODE);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            SignIns signIns = signIns(p);
            signIns.start(Network.WHATSAPP);
            p.waitFor("document.getElementById('field-phone_number') !== null");
            signIns.submit(Map.of("phone_number", "+573001234567"));
            p.waitFor("document.querySelector('#sign-in .shown .code')?.textContent === 'ABCD-1234'");
            var _ = p.eval("setTimeout(() => location.reload(), 0) && 0");
            p.waitFor("document.querySelector('.chats .chat') !== null && document.querySelector('#sign-in .shown .code')?.textContent === 'ABCD-1234'");
            assertEquals(1, bridge.submitted().size(), "the same step, not a new sign-in");
            assertEquals(List.of("phone"), bridge.started());
        }
    }
}
