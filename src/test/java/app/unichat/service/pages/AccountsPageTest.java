package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Option;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.FakeSession;
import app.unichat.service.ToldService;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Cuentas, as the core draws it for any window. */
class AccountsPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private static final Account DISCORD = new Account("discord-1", Network.DISCORD, "ana#1", AccountStatus.CONNECTED, null);
    private static final Account TELEGRAM = new Account("telegram-1", Network.TELEGRAM, "+57 300", AccountStatus.CONNECTED, null);
    private static final Account WHATSAPP = new Account("whatsapp-1", Network.WHATSAPP, "+57 301", AccountStatus.ERROR, null);

    @BeforeEach
    void prefs() { Core.use(new MemoryPreferences(dir)); }

    @AfterEach
    void back() { Core.use(before); }

    private static Context context(AccountsDemo svc, Runnable changed) { return Contexts.of(svc, new FakeSession(), changed); }

    @Test
    void eachAccountHasItsStatusAndItsActions() {
        Drawn d = new AccountsPage().draw(context(new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP), () -> { }));
        assertEquals(I18n.t("accounts.status.connected"), d.item("account.discord-1.status").label());
        assertEquals(Tone.OK, d.item("account.discord-1.status").tone());
        assertEquals(I18n.t("accounts.status.error"), d.item("account.whatsapp-1.status").label());
        assertEquals(Tone.ERROR, d.item("account.whatsapp-1.status").tone());
        assertTrue(d.has("account.discord-1.servers"));
        assertFalse(d.has("account.telegram-1.servers"));
        assertTrue(d.has("account.telegram-1.sync"));
        assertFalse(d.has("account.whatsapp-1.sync"));
        Item menu = d.item("account.telegram-1.menu");
        assertEquals(Kind.MENU, menu.kind());
        assertEquals(List.of("rename", "addAnother", "disconnect"), menu.options().stream().map(Option::id).toList());
        assertEquals(I18n.t("accounts.optionsA11y", "+57 300"), menu.a11y());
    }

    @Test
    void renamingKeepsTheAliasAndABlankOneClearsIt() throws Exception {
        AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP);
        Context c = context(svc, () -> { });
        AccountsPage page = new AccountsPage();
        page.draw(c).press("account.telegram-1.menu", "rename").get();
        Step step = Objects.requireNonNull(c.steps().step("accounts"));
        step.draw(c).set("rename.name", "Personal");
        step.draw(c).press("rename.save", "").get();
        assertEquals("Personal", Core.preferences().accountAlias("telegram-1"));
        assertNull(c.steps().step("accounts"), "saved, the list shows again");
        page.draw(c).press("account.telegram-1.menu", "rename").get();
        Step again = Objects.requireNonNull(c.steps().step("accounts"));
        assertEquals("Personal", again.draw(c).item("rename.name").value());
        again.draw(c).set("rename.name", "  ");
        again.draw(c).press("rename.save", "").get();
        assertNull(Core.preferences().accountAlias("telegram-1"));
    }

    @Test
    void disconnectingIsAskedThenToldEitherWay() throws Exception {
        AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP);
        Semaphore told = new Semaphore(0);
        Context c = context(svc, told::release);
        new AccountsPage().draw(c).press("account.whatsapp-1.menu", "disconnect").get();
        Drawn asked = Objects.requireNonNull(c.steps().step("accounts")).draw(c);
        assertEquals(I18n.t("accounts.disconnectTitle"), asked.page().title());
        assertEquals(Tone.DANGER, asked.item("disconnect.yes").tone());
        assertTrue(svc.disconnected().isEmpty(), "asked first");
        asked.press("disconnect.yes", "").get();
        assertEquals(List.of("whatsapp-1"), svc.disconnected());
        assertEquals(List.of(I18n.t("accounts.disconnected", "+57 301")), Contexts.TOASTS);
        assertNull(c.steps().step("accounts"));

        svc.disconnectFails(new IllegalStateException("bridge down"));
        Contexts.TOASTS.clear();
        new AccountsPage().draw(c).press("account.whatsapp-1.menu", "disconnect").get();
        Objects.requireNonNull(c.steps().step("accounts")).draw(c).press("disconnect.yes", "").get();
        assertEquals(List.of(I18n.t("accounts.disconnectFailed", "bridge down")), Contexts.TOASTS);
    }

    @Test
    void discordServersAreBridgedOrNot() throws Exception {
        AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP);
        Semaphore told = new Semaphore(0);
        Context c = context(svc, told::release);
        new AccountsPage().draw(c).press("account.discord-1.servers", "").get();
        Step step = Objects.requireNonNull(c.steps().step("accounts"));
        Drawn d = step.draw(c);
        assertEquals("true", d.item("guild.g2").value());
        assertEquals(List.of("guild.g2", "guild.g1"), d.page().groups().stream().flatMap(g -> g.items().stream())
                .map(Item::id).filter(id -> id.startsWith("guild.")).toList(), "bridged ones first");
        assertEquals(I18n.t("discord.servers.count", 1, 2), d.item("guilds.count").label());
        d.set("guild.g1", "true");
        assertEquals(List.of("g1=true"), svc.toggled());
        assertEquals(List.of(I18n.t("discord.servers.on", "Alpha")), Contexts.TOASTS);
        assertEquals("true", step.draw(c).item("guild.g1").value());
        step.draw(c).set("guilds.search", "zet");
        assertEquals(List.of("guild.g2"), step.draw(c).page().groups().stream().flatMap(g -> g.items().stream())
                .map(Item::id).filter(id -> id.startsWith("guild.")).toList(), "searched");
    }

    @Test
    void addingSetsTheSignInSheet() throws Exception {
        AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP);
        Context c = context(svc, () -> { });
        new AccountsPage().draw(c).press("accounts.add", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "addAccount"), c.place().place().sheet());
        new AccountsPage().draw(c).press("account.telegram-1.menu", "addAnother").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.TELEGRAM, "addAccount"), c.place().place().sheet());
        svc.show();
        Drawn none = new AccountsPage().draw(c);
        assertEquals(I18n.t("accounts.empty"), none.item("accounts.empty").label());
    }

    @Test
    void telegramsSyncSaysItIsWorkingThenHowItWent() throws Exception {
        AccountsDemo svc = new AccountsDemo(DISCORD, TELEGRAM, WHATSAPP);
        Context c = context(svc, () -> { });
        new AccountsPage().draw(c).press("account.telegram-1.sync", "").get();
        assertEquals(List.of(I18n.t("accounts.syncing"), I18n.t("accounts.synced")), Contexts.TOASTS);
    }

    @Test
    void anAccountChangeRedrawsTheListInEveryWindow() throws Exception {
        ToldService svc = new ToldService();
        app.unichat.support.ManualLater later = new app.unichat.support.ManualLater();
        app.unichat.service.WindowViews views = app.unichat.service.WindowViews.start(svc,
                app.unichat.service.WindowStates.inMemory(), later, java.time.Clock.systemUTC());
        try {
            Semaphore told = new Semaphore(0);
            views.settings("w").onChanged(told::release);
            svc.accounts(TELEGRAM);
            later.runAll();
            assertTrue(told.tryAcquire(), "the windows heard it");
        } finally {
            app.unichat.service.WindowViews.forget(svc);
        }
    }
}
