package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.Core;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.BridgeAccess.DiscordGuild;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

import static app.unichat.web.WebSettingsSteps.item;
import static app.unichat.web.WebSettingsSteps.itemQuery;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Ajustes → Cuentas in the web window: each account's state and what can be done with it, and adding one. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebAccountsUiTest {
    private static final Account DISCORD = new Account("discord-1", Network.DISCORD, "ana#1", AccountStatus.CONNECTED, null);
    private static final Account TELEGRAM = new Account("telegram-1", Network.TELEGRAM, "+57 300", AccountStatus.CONNECTED, null);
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
}
