package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowState;
import app.unichat.service.MockChatService;
import app.unichat.service.OwnPages;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.service.pages.Book;
import app.unichat.service.pages.Context;
import app.unichat.service.pages.Drawn;
import app.unichat.service.pages.Form;
import app.unichat.service.pages.PageMaker;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.ZoneId;
import java.util.List;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.settled;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Settings in the web window: the core's pages ({@code settings}), drawn as it says and set through it. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebSettingsUiTest {
    private final MockChatService svc = new MockChatService();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.system(ZoneId.systemDefault()));
    private final boolean preview = Settings.get().notificationPreview();

    @AfterEach
    void clean() {
        Core.preferences().setNotificationPreview(preview);
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
    }

    @Test
    void notificationsAreSetAndDesktopOnlyRowsSaySo() throws Exception {
        Core.preferences().setNotificationPreview(true);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "notifications");
            p.click(WebSettingsSteps.item("notifications.preview") + " input");
            settled(p);
            assertFalse(Core.preferences().notificationPreview(), "the core has it");
            String help = Present.of(p.text(WebSettingsSteps.item("notifications.tray") + " .help"));
            assertTrue(help.endsWith(I18n.t("settings.desktopOnly")), help);
            SettingsPages.Page page = views.settings(WebSettingsSteps.windowId(p)).page();
            List<String> names = page.groups().stream().flatMap(g -> g.items().stream())
                    .filter(i -> i.kind() == SettingsPages.Kind.TOGGLE).map(SettingsPages.Item::a11y).toList();
            p.eval("document.querySelector('#settings-close').focus(); 0");
            for (String name : names) {
                p.key("Tab");
                p.waitFor("document.activeElement?.getAttribute('role') === 'switch' && document.activeElement.getAttribute('aria-label') === "
                        + quoted(name));
            }
        }
    }

    @Test
    void theProfileSaysWhoAndLogsOut() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "profile");
            assertEquals(app.unichat.support.Formats.initials(svc.myDisplayName()),
                    Present.of(p.text(WebSettingsSteps.item("profile.avatar") + " .avatar")));
            assertEquals(svc.myDisplayName(), Present.of(p.text(WebSettingsSteps.item("profile.name") + " .line")));
            p.click(WebSettingsSteps.item("profile.logout") + " button");
            p.waitFor("document.querySelector('main.signin') !== null");
        }
    }

    @Test
    void theShortcutsAreTheCoresTable() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "shortcuts");
            SettingsPages.Page page = views.settings(WebSettingsSteps.windowId(p)).page();
            List<String> keys = page.groups().stream().flatMap(g -> g.items().stream()).map(SettingsPages.Item::value).toList();
            assertEquals(String.join("\n", keys), p.eval("[...document.querySelectorAll('#settings kbd')].map(k => k.textContent).join('\\n')"));
        }
    }

    @Test
    void theNavShowsEveryPageAndKeepsThePlace() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "notifications");
            String window = WebSettingsSteps.windowId(p);
            assertEquals(views.settings(window).nav().size(), Integer.parseInt(Present.of(p.eval("document.querySelectorAll('.settings-nav button').length"))));
            p.click(".settings-nav button[data-page=privacy]");
            p.waitFor("document.querySelector('#settings')?.dataset.page === 'privacy'");
            assertEquals("privacy", WindowStates.shared().of(window).place().sheet().page());
            p.eval("location.reload(); 0");
            p.waitFor("document.querySelector('#settings')?.dataset.page === 'privacy'");
        }
    }

    @Test
    void aChangeFromElsewhereIsDrawn() throws Exception {
        Core.preferences().setNotificationPreview(true);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "notifications");
            Core.preferences().setNotificationPreview(false);
            later.runAll(); // the changes' pause
            p.waitFor(WebSettingsSteps.itemQuery("notifications.preview") + ".querySelector('input').checked === false");
        }
    }

    @Test
    void theGearOpensSettingsOnTheFirstPage() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSteps.ready(p, core);
            p.click(".rail [data-id=settings]");
            String first = views.settings(WebSettingsSteps.windowId(p)).nav().getFirst().id();
            p.waitFor("document.querySelector('#settings')?.dataset.page === " + quoted(first));
            assertEquals(views.settings(WebSettingsSteps.windowId(p)).page().title(), p.text("#settings-title"));
        }
    }

    /** A held secret shows nothing of what was typed, while a field whose value is the dot itself shows it. */
    @Test
    void onlyASecretHeldShowsEmpty() throws Exception {
        OwnPages.use(views, new Book(List.of(new PageMaker() {
            @Override public String id() { return "dots"; }

            @Override public String titleKey() { return "settings.title"; }

            @Override public boolean listed() { return true; }

            @Override
            public Drawn draw(Context c) {
                return new Form("dots", "Dots").field("dots.field", "Field", "", SettingsPages.HELD, "", v -> { })
                        .secret("dots.secret", "Secret", "", "", true, v -> { }).done();
            }
        })));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "dots");
            assertEquals(SettingsPages.HELD, p.eval(WebSettingsSteps.itemQuery("dots.field") + ".querySelector('input').value"));
            assertEquals("", p.eval(WebSettingsSteps.itemQuery("dots.secret") + ".querySelector('input').value"));
        }
    }

    /** A held secret stays typed when a group comes above it, or a line into it: the page's shape changes, its group doesn't. */
    @Test
    void aHeldSecretStaysWhenAGroupComesAboveIt() throws Exception {
        java.util.concurrent.atomic.AtomicReference<String> typed = new java.util.concurrent.atomic.AtomicReference<>("");
        java.util.concurrent.atomic.AtomicBoolean said = new java.util.concurrent.atomic.AtomicBoolean();
        OwnPages.use(views, new Book(List.of(new PageMaker() {
            @Override public String id() { return "said"; }

            @Override public String titleKey() { return "settings.title"; }

            @Override public boolean listed() { return true; }

            @Override
            public Drawn draw(Context c) {
                Form f = new Form("said", "Said");
                if (said.get()) f.group("Said").text("said.line", "Tried", "", SettingsPages.Tone.PLAIN);
                f.group("Keys");
                if (said.get()) f.text("Not yet", SettingsPages.Tone.PLAIN); // a line with no id of its own, first in the group
                return f.secret("said.secret", "Secret", "", "", !typed.get().isEmpty(), typed::set)
                        .button("said.go", "Go", SettingsPages.Tone.PLAIN, () -> {
                            said.set(true);
                            return java.util.concurrent.CompletableFuture.completedFuture("");
                        }).done();
            }
        })));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "said");
            p.type(WebSettingsSteps.item("said.secret") + " input", "abc");
            settled(p);
            p.click(WebSettingsSteps.item("said.go") + " button");
            p.waitFor(WebSettingsSteps.itemQuery("said.line") + " !== null");
            assertEquals("abc", typed.get(), "the core holds it");
            assertEquals("abc", p.eval(WebSettingsSteps.itemQuery("said.secret") + ".querySelector('input').value"));
        }
    }

    @Test
    void closingTheSheetLeavesSettings() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "notifications");
            p.key("Escape");
            p.waitFor("document.getElementById('settings') === null");
            assertEquals(WindowState.Sheet.Kind.NONE,
                    WindowStates.shared().of(WebSettingsSteps.windowId(p)).place().sheet().kind());
        }
    }

    /** Ajustes is a dialog that keeps the keyboard: Tab and Shift+Tab go round it, never to the list under it. */
    @Test
    void theKeyboardStaysInTheSettings() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            WebSettingsSteps.open(p, core, views, "notifications");
            settled(p);
            WebSteps.tabStaysIn(p, ".settings-sheet", "#settings-close");
        }
    }
}
