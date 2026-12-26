package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.Core;
import app.unichat.api.LocalBridges;
import app.unichat.api.SignIns;
import app.unichat.api.TelegramApiKeys;
import app.unichat.api.WindowState;
import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.FakeTelegramKeys;
import app.unichat.service.ScriptedBridgeSignIn;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.page;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window signs in as the core says: its first screen, the picker and each network's way in. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebSignInUiTest {
    /** A server where LinkedIn's bridge isn't installed. */
    private final BridgeDemo svc = new BridgeDemo() {
        @Override public List<Network> availableNetworks() {
            return super.availableNetworks().stream().filter(n -> n != Network.LINKEDIN).toList();
        }
    };

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    /** The id the page speaks to the core as. */
    static String windowId(WebPage p) throws java.io.IOException, InterruptedException {
        return Present.of(p.eval("import('./client.js').then(m => m.windowId)"));
    }

    private static WindowState.Sheet sheet(String window) {
        return WindowStates.shared().of(window).place().sheet();
    }

    @Test
    void theFirstScreenSaysWhatTheCoreSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page(core));
            p.waitFor("document.getElementById('own-server') !== null && document.documentElement.dataset.calls === '0'");
            assertEquals("0", p.eval("String(document.querySelectorAll('#own-server [required]').length)"));
            p.click("#own-server button[type=submit]");
            p.waitFor("document.getElementById('error')?.textContent === " + quoted(I18n.t("login.fillAll")));
            assertEquals(I18n.t("login.help.address"), p.eval("document.getElementById('help').getAttribute('href')"));
            assertTrue(String.valueOf(p.eval("document.getElementById('help').getAttribute('rel')")).contains("noopener"));
            assertEquals(I18n.t("login.noServerHelp"), p.text("#help"));
        }
    }

    @Test
    void thePickerListsEveryNetworkTheCoreGives() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String window = windowId(p);
            SignIns signIns = WindowViews.of(svc).signIns(window);
            signIns.start(null);
            SignIns.View v = signIns.view();
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === " + v.choices().size());
            assertEquals(v.title(), p.text("#sign-in h2"));
            assertEquals(v.note(), p.text("#sign-in .note"));
            SignIns.Choice first = v.choices().getFirst();
            assertEquals(first.title(), p.text("#sign-in .choice .title"));
            assertEquals(first.detail(), p.text("#sign-in .choice .detail"));
            assertEquals(first.a11y(), p.eval("document.querySelector('#sign-in .choice').getAttribute('aria-label')"));
            int linkedin = v.choices().stream().map(SignIns.Choice::id).toList().indexOf("network:LINKEDIN");
            assertEquals("true", p.eval("String(document.querySelectorAll('#sign-in .choice')[" + linkedin + "].disabled)"));
            assertEquals(I18n.t("common.back"), p.eval("document.querySelector('#sign-in button.back').getAttribute('aria-label')"));
            assertEquals("dialog", p.eval("document.getElementById('sign-in').getAttribute('role')"));

            var _ = p.eval("document.querySelector('#sign-in button.back').focus()");
            int enabled = (int) v.choices().stream().filter(SignIns.Choice::enabled).count();
            for (int i = 0; i < enabled + 1; i++) p.key("Tab"); // past close, then every card that can be pressed
            assertEquals("network:" + Network.X.name(), p.eval("document.activeElement.dataset.id"), "Tab reaches every card in order");
            p.key("Enter");
            settled(p);
            WebSteps.until(p, "true");
            assertEquals(Network.X, sheet(window).network());

            WindowStates.shared().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "addAccount"));
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === " + v.choices().size());
            p.click("#sign-in button.back");
            settled(p);
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "accounts"), sheet(window));
            p.waitFor("document.getElementById('sign-in') === null");
        }
    }

    @Test
    void aSheetClosedAndOpenedAgainStillHearsTheCore() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String window = windowId(p);
            SignIns signIns = WindowViews.of(svc).signIns(window);
            // The page's calls may reach the core in any order: one that would stop hearing is held until the sheet is back.
            var _ = p.eval("(() => { const f = window.fetch; window.held = []; window.holding = 0;"
                    + " window.fetch = (u, o) => { if (o && typeof o.body === 'string' && o.body.includes('\"onChanged\"') && o.body.includes('[null]')) {"
                    + " window.holding++; return new Promise(r => window.held.push(() => r(f(u, o).finally(() => window.holding--)))); }"
                    + " return f(u, o); }; return true; })()");
            signIns.start(null);
            p.waitFor("document.querySelector('#sign-in .choice') !== null");
            WindowStates.shared().of(window).closeSheet();
            p.waitFor("document.getElementById('sign-in') === null");
            signIns.start(null);
            p.waitFor("document.querySelector('#sign-in .choice') !== null");
            var _ = p.eval("window.held.splice(0).forEach(go => go()); true");
            p.waitFor("window.holding === 0");
            signIns.start(Network.X);
            String title = signIns.view().title();
            p.waitFor("document.querySelector('#sign-in h2')?.textContent === " + quoted(title));
        }
    }

    /** Telegram asks for the person's own keys first, drawn by the settings' item controls; right ones go on to the bridge. */
    @Test
    void telegramAsksForYourOwnKeysFirst() throws Exception {
        TelegramApiKeys keysBefore = Core.telegramKeys();
        LocalBridges bridgesBefore = Core.localBridges();
        FakeTelegramKeys keys = new FakeTelegramKeys();
        Core.use(keys);
        Core.use(LocalBridges.NONE);
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", "Pair with a code"), new BridgeSignIn.Flow("qr", "QR", "Scan a QR"));
        svc.signIn = bridge;
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String window = windowId(p);
            WindowViews.of(svc).signIns(window).start(Network.TELEGRAM);
            p.waitFor(itemQuery("telegram.save") + " !== null");
            assertEquals("TELEGRAM_KEYS", p.eval("document.getElementById('sign-in').dataset.screen"));
            assertEquals("password", p.eval(itemQuery("telegram.hash") + ".querySelector('input').type"));
            assertEquals("", p.eval(itemQuery("telegram.hash") + ".querySelector('input').value"));
            assertEquals(I18n.t("accounts.saveContinue"), p.text("#sign-in " + item("telegram.save") + " button"));

            p.type("#sign-in " + item("telegram.id") + " input", "x");
            p.click("#sign-in " + item("telegram.save") + " button");
            p.waitFor(itemQuery("telegram.result") + "?.textContent === " + quoted("api_id: digits only"));
            assertEquals("", keys.apiId(), "nothing saved");

            var _ = p.eval(itemQuery("telegram.id") + ".querySelector('input').select()"); // typed over
            p.type("#sign-in " + item("telegram.id") + " input", "1234567");
            p.type("#sign-in " + item("telegram.hash") + " input", "0123456789abcdef0123456789abcdef");
            p.click("#sign-in " + item("telegram.save") + " button");
            p.waitFor("document.getElementById('sign-in')?.dataset.screen === 'FLOWS'");
            assertEquals("1234567", keys.apiId());
            assertEquals("0123456789abcdef0123456789abcdef", keys.apiHash());
        } finally {
            Core.use(keysBefore);
            Core.use(bridgesBefore);
        }
    }

    /** Signing out withdraws the sign-ins' role and what heard it: signed in again, the sheet still hears the core. */
    @Test
    void theSheetStillHearsTheCoreAfterSigningOutAndInAgain() throws Exception {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page(core));
            WebSteps.until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            WebSteps.until(p, WebSteps.LISTED);
            String window = windowId(p);
            WindowState.Sheet adding = new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "addAccount");
            WindowStates.shared().of(window).showSheet(adding);
            WebSteps.until(p, "document.querySelector('#sign-in .choice:not(:disabled)') !== null");
            WindowStates.shared().of(window).closeSheet();
            WebSteps.until(p, "document.getElementById('sign-in') === null");
            p.click("#sign-out");
            WebSteps.until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            WebSteps.until(p, WebSteps.LISTED);
            WindowStates.shared().of(window).showSheet(adding);
            WebSteps.until(p, "document.querySelector('#sign-in .choice:not(:disabled)') !== null");
            String picker = Present.of(p.eval("document.getElementById('sign-in').dataset.screen"));
            // Telegram's own way in, chosen by the core (no browser opens for it): the sheet hears the change.
            WindowStates.shared().of(window).showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, Network.TELEGRAM, "addAccount"));
            WebSteps.until(p, "document.getElementById('sign-in')?.dataset.screen !== " + quoted(picker));
            WindowStates.shared().of(window).closeSheet();
        }
    }

    /** The sign-in is a dialog that keeps the keyboard: Tab and Shift+Tab go round it, never to the page under it. */
    @Test
    void theKeyboardStaysInTheSignIn() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            SignIns signIns = WindowViews.of(svc).signIns(windowId(p));
            signIns.start(null);
            p.waitFor("document.querySelectorAll('#sign-in .choice').length === " + signIns.view().choices().size());
            settled(p);
            WebSteps.tabStaysIn(p, "#sign-in", "#sign-in button.close");
        }
    }
}
