package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.Computer;
import app.unichat.api.Core;
import app.unichat.cloud.VaultFixture;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeSession;
import app.unichat.service.SignInOutcome;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Ajustes → Cuentas in the web window: each account's state and what can be done with it, adding one, what the vault
 * signed in by itself (X's PIN asked), what's missing here, and recovering from the cloud on a fresh computer.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebAccountsUiTest {
    private static final Account DISCORD = new Account("discord-1", Network.DISCORD, "ana#1", AccountStatus.CONNECTED, null);
    private static final Account TELEGRAM = new Account("telegram-1", Network.TELEGRAM, "+57 300", AccountStatus.CONNECTED, null);
    private static final String PASSWORD = "una contraseña larga";
    @TempDir
    Path dir;
    private final AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM);
    /** Every change told at once, on a thread of its own. */
    private final Later now = (ms, r) -> {
        Thread.ofVirtual().start(r);
        return () -> { };
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));

    @AfterEach
    void clean() {
        Core.preferences().setAccountAlias(TELEGRAM.id(), null);
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    private static void choose(WebPage p, String accountId, String option) throws java.io.IOException, InterruptedException {
        p.click(item("account." + accountId + ".menu") + " button[aria-haspopup]");
        p.click(item("account." + accountId + ".menu") + " [data-option=" + quoted(option) + "]");
    }

    private static void toast(WebPage p, String text) throws java.io.IOException, InterruptedException {
        p.waitFor("document.querySelector('#toast')?.textContent === " + quoted(text));
    }

    @Test
    void eachAccountShowsItsStateAndActions() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "accounts");
            assertEquals(I18n.t("accounts.status.connected"), p.text(item("account.discord-1.status") + " .line"));

            choose(p, "telegram-1", "rename");
            p.waitFor(itemQuery("rename.name") + " !== null");
            p.type(item("rename.name") + " input", "Personal");
            settled(p);
            p.click(item("rename.save") + " button");
            p.waitFor(itemQuery("account.telegram-1.name") + "?.querySelector('.line')?.textContent === 'Personal'");
            assertEquals("Personal", Core.preferences().accountAlias(TELEGRAM.id()));

            p.click(item("account.telegram-1.sync") + " button");
            toast(p, I18n.t("accounts.synced"));

            p.click(item("account.discord-1.servers") + " button");
            p.waitFor(itemQuery("guild.g1") + " !== null");
            p.click(item("guild.g1") + " input");
            toast(p, I18n.t("discord.servers.on", "Alpha"));
            assertEquals(List.of("g1=true"), svc.toggled());
            p.click("#settings-back");
            p.waitFor(itemQuery("account.discord-1.menu") + " !== null");

            choose(p, "discord-1", "disconnect");
            p.waitFor(itemQuery("disconnect.yes") + " !== null");
            p.click(item("disconnect.yes") + " button");
            toast(p, I18n.t("accounts.disconnected", "ana#1"));
            assertEquals(List.of("discord-1"), svc.disconnected());
        }
    }

    @Test
    void addingAnAccountOpensTheSignInSheet() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "accounts");
            p.click(item("accounts.add") + " button");
            settled(p);
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "addAccount"),
                    WindowStates.shared().of(WebSettingsSteps.windowId(p)).place().sheet());
        }
    }

    @Test
    void aStrangersNamesAreText() throws Exception {
        String markup = "<img src=x onerror=\"window.bad=1\">";
        svc.show(new Account("discord-2", Network.DISCORD, "<b>ana</b>" + markup, AccountStatus.CONNECTED, null));
        svc.guilds(new DiscordGuild("g9", markup, false));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "accounts");
            assertEquals("<b>ana</b>" + markup, p.text(item("account.discord-2.name") + " .line"));
            p.click(item("account.discord-2.servers") + " button");
            p.waitFor(itemQuery("guild.g9") + " !== null");
            assertEquals(markup, p.text(item("guild.g9") + " label"));
            assertEquals("undefined", p.eval("typeof window.bad"));
        }
    }

    @Test
    void sharedSignInsSayHowTheyWentAndAskXsPin() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", SignInOutcome.State.NEEDS_PIN, null, null),
                new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.FAILED, "the token expired", null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "accounts");
            assertEquals(I18n.t("sharedSignIn.failed") + " — the token expired", p.text(item("signIn.1") + " .help"));
            assertEquals("password", p.eval(itemQuery("signIn.0.pin") + ".querySelector('input').type"), "typed unseen");
            p.type(item("signIn.0.pin") + " input", "12a4");
            settled(p);
            p.click(item("signIn.0.send") + " button");
            p.waitFor("document.querySelector('#settings-error')?.textContent === " + quoted(I18n.t("sharedSignIn.pinShape")));
            assertEquals(List.of(), svc.pins, "checked in the core, never sent");
            p.waitFor(itemQuery("signIn.0.pin") + ".querySelector('input').value === ''"); // used up: the core holds it no more
            p.type(item("signIn.0.pin") + " input", "1234");
            settled(p);
            p.click(item("signIn.0.send") + " button");
            toast(p, "X · 99: " + I18n.t("sharedSignIn.signedIn"));
            assertEquals(List.of("X 99 1234"), svc.pins);
            p.click(item("signIn.1.again") + " button");
            settled(p);
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.INSTAGRAM, "addAccount"),
                    WindowStates.shared().of(WebSettingsSteps.windowId(p)).place().sheet(), "that network's sign-in");
        }
    }

    @Test
    void whatIsMissingHereIsListedUnderTheAccounts() throws Exception {
        FakeCloud cloud = new FakeCloud();
        cloud.computers = List.of(new Computer("m-1", "<b>Escritorio</b>", java.time.Instant.now(),
                List.of(new Computer.Signed("whatsapp", "Personal", true), new Computer.Signed("gmessages", "+57 300", true))));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            views.useSession(new FakeSession(cloud)); // after the core's start, which gives the demo's session
            WebSettingsSteps.open(p, core, views, "accounts");
            p.waitFor(itemQuery("missing.0") + " !== null");
            assertEquals("true", p.eval("String(!!(" + itemQuery("account.telegram-1.status") + ".compareDocumentPosition("
                    + itemQuery("missing.0") + ") & Node.DOCUMENT_POSITION_FOLLOWING))"), "under the accounts");
            assertEquals(I18n.t("missingHere.linkHereA11y", "WhatsApp", "Personal"),
                    p.eval(itemQuery("missing.0.link") + ".querySelector('button').getAttribute('aria-label')"));
            p.click(item("missing.1.bring") + " button");
            p.waitFor(itemQuery("missing.warning") + " !== null");
            assertEquals(I18n.t("missingHere.bringWarning", "<b>Escritorio</b>"), p.text(item("missing.warning") + " .line"), "a computer's name is text");
            p.click(item("missing.bring") + " button");
            settled(p);
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.GOOGLE_MESSAGES, "addAccount"),
                    WindowStates.shared().of(WebSettingsSteps.windowId(p)).place().sheet());
        }
    }

    @Test
    void recoveringFromTheCloudConnectsRunsAndSaysWhatCame() throws Exception {
        AccountsDemo fresh = new AccountsDemo(); // no network yet: a fresh computer
        WindowViews freshViews = WindowViews.start(fresh, WindowStates.shared(), now, Clock.system(ZoneId.systemDefault()));
        app.unichat.api.CloudAccounts accountsBefore = Core.cloudAccounts();
        try (VaultFixture account = new VaultFixture(dir)) {
            Core.use(app.unichat.cloud.CloudAccountsRole.ROLE);
            account.notConnected();
            account.otherComputerMadeIt(PASSWORD);
            account.otherSent(java.util.Map.of("ui.theme", "DARK"), "{}", "{\"!familia:demo\":[\"$fijado\"]}", "0a1b 2026-11.jsonl", "{}");
            account.damagePart("unichat-pinned.json");
            try (CoreAlone core = CoreAlone.start(fresh); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
                freshViews.useSession(new FakeSession(account.cloud())); // after the core's start, which gives the demo's session
                WebSettingsSteps.open(p, core, freshViews, "accounts");
                p.waitFor(itemQuery("accounts.recover") + " !== null");
                p.click(item("accounts.recover") + " button");
                p.waitFor(itemQuery("cloud.service") + " !== null");
                p.click(item("cloud.service") + " [data-option=" + quoted("OTHER") + "]");
                p.waitFor(itemQuery("cloud.url") + " !== null");
                p.type(item("cloud.url") + " input", account.url());
                p.type(item("cloud.user") + " input", "u");
                p.type(item("cloud.secret") + " input", "p");
                settled(p);
                p.click(item("cloud.connect") + " button");
                p.waitFor(itemQuery("vault.open.PASSWORD.secret") + " !== null");
                p.type(item("vault.open.PASSWORD.secret") + " input", PASSWORD);
                settled(p);
                p.click(item("vault.open.PASSWORD") + " button");
                p.waitFor("document.querySelector('#settings').textContent.includes(" + quoted(I18n.t("recover.applied")) + ")");
                assertEquals("✓ " + I18n.t("recover.part.settings"),
                        p.eval("[...document.querySelectorAll('[data-item^=\"recover.came.\"] .line')].map(e => e.textContent)"
                                + ".find(t => t.endsWith(" + quoted(I18n.t("recover.part.settings")) + "))"), "what came is ticked");
                String unopened = I18n.t("recover.partUnopened", I18n.t("recover.part.pinned"));
                assertEquals("✗ " + unopened, p.eval("[...document.querySelectorAll('[data-item^=\"recover.came.\"] .line')].map(e => e.textContent)"
                        + ".find(t => t.endsWith(" + quoted(unopened) + "))"), "a damaged part says it didn't open");
                p.click("#settings-back");
                p.waitFor(itemQuery("accounts.add") + " !== null");
            }
        } finally {
            Core.use(accountsBefore);
            WindowViews.forget(fresh);
            fresh.stop();
        }
    }
}
