package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.Folder;
import app.unichat.service.ListedService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window's menus and the questions they ask are the core's ({@code chatList.menu}, {@code act}): it draws them and tells the choice. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebMenusUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final String MENU = "#menu";
    /** A function of the page: an element's text against the menu's background, as WCAG measures contrast. */
    private static final String CONTRAST = "(e => { const rgb = c => { const x = document.createElement('canvas').getContext('2d');"
            + " x.fillStyle = c; x.fillRect(0, 0, 1, 1); return [...x.getImageData(0, 0, 1, 1).data].slice(0, 3); };"
            + " const lum = c => rgb(c).map(v => v / 255).map(v => v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)"
            + ".reduce((s, v, i) => s + v * [0.2126, 0.7152, 0.0722][i], 0);"
            + " const fg = lum(getComputedStyle(e).color), bg = lum(getComputedStyle(document.getElementById('menu')).backgroundColor);"
            + " return String((Math.max(fg, bg) + 0.05) / (Math.min(fg, bg) + 0.05)); })";

    /** Records what the menus asked of it. */
    private static final class MenuService extends ListedService {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<Void> setFavorite(String id, boolean v) {
            calls.add("favorite " + id + " " + v);
            return super.setFavorite(id, v);
        }

        /** While set, a rename waits for it (the core slow to answer), then fails with what it holds, if anything. */
        volatile @Nullable CompletableFuture<@Nullable String> renaming;
        final CountDownLatch renameAsked = new CountDownLatch(1);

        @Override public void renameFolder(String id, String name) {
            CompletableFuture<@Nullable String> held = renaming;
            if (held != null) {
                renameAsked.countDown();
                String refusal;
                try {
                    refusal = held.get();
                } catch (InterruptedException | ExecutionException e) {
                    throw new IllegalStateException(e);
                }
                if (refusal != null) throw new IllegalArgumentException(refusal);
            }
            super.renameFolder(id, name);
        }
    }

    private final MenuService svc = new MenuService();

    @BeforeEach
    void start() {
        // The core's own timers: a chat or folder changed redraws the list after its pause, as it does for a person.
        WindowViews.start(svc, WindowStates.shared(), app.unichat.support.Later.REAL, Clock.fixed(NOW, ZoneOffset.UTC));
        svc.setAccounts(new Account("t", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null),
                new Account("d", Network.DISCORD, "Juegos", AccountStatus.CONNECTED, null));
        Chat g = ListedService.chat("!g", Network.TELEGRAM, "Familia", NOW.minusSeconds(60));
        g.setGroup(true);
        g.setPrefKey("telegram:!g");
        Chat s = ListedService.chat("!s", Network.DISCORD, "Juegos", NOW.minusSeconds(120));
        s.setSpace(true);
        s.setPrefKey("discord:!s");
        svc.put(g, s);
    }

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private static String row(String id) {
        return ".rows .row[data-id=" + quoted(id) + "]";
    }

    private static String menuButton(String id) {
        return ".rows .row-item:has(> .row[data-id=" + quoted(id) + "]) .row-menu";
    }

    private static String item(String id) {
        return MENU + " .menu-item[data-id=" + quoted(id) + "]";
    }

    /** Clicks what {@code selector} finds once the page shows it (an item of a menu just asked for). */
    private static void pick(WebPage p, String selector) throws IOException, InterruptedException {
        p.waitFor("!!document.querySelector(" + quoted(selector) + ")");
        p.click(selector);
    }

    private static WindowState.Place place(WebPage p) throws IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p)).place();
    }

    /** The labels of the menu's first level, in order, as the page shows them. */
    private static String shownLabels(WebPage p) throws IOException, InterruptedException {
        return Present.of(p.eval("[...document.querySelectorAll('#menu > .menu-items > li > .menu-item .label')]"
                + ".map(l => l.textContent).join('|')"));
    }

    private static String labels(List<app.unichat.api.MenuItem> items) {
        return String.join("|", items.stream().map(app.unichat.api.MenuItem::label).toList());
    }

    private static void closed(WebPage p, String selector) throws IOException, InterruptedException {
        p.waitFor("!document.querySelector(" + quoted(selector) + ")");
    }

    private static void focused(WebPage p, String selector) throws IOException, InterruptedException {
        p.waitFor("document.activeElement === document.querySelector(" + quoted(selector) + ")");
    }

    private static Folder folder(MenuService svc) {
        return svc.folders().getFirst();
    }

    @Test
    void aChatsMenuDoesWhatItSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String expected = labels(WindowViews.of(svc).list(windowId(p)).menu("!g"));
            p.rightClick(row("!g"));
            p.waitFor("!!document.querySelector('#menu')");
            assertEquals(expected, shownLabels(p), "the core's items, in its order");
            assertEquals(I18n.t("chatMenu.markUnread"), p.text(item("unread") + " .label"));
            assertTrue(Boolean.parseBoolean(p.eval("document.querySelector(" + quoted(item("leave")) + ").classList.contains('danger')")));
            p.key("Escape");
            closed(p, MENU);
            focused(p, row("!g"));

            assertEquals(I18n.t("web.rowMenu"), p.eval("document.querySelector(" + quoted(menuButton("!g")) + ").getAttribute('aria-label')"));
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector('#menu')");
            assertEquals(expected, shownLabels(p));
            pick(p, item("favorite"));
            closed(p, MENU);
            settled(p);
            assertEquals(List.of("favorite !g true"), svc.calls, "Favorite favorites it");
            focused(p, menuButton("!g"));

            p.click(menuButton("!g"));
            focused(p, item("read") + ", " + item("unread"));
            p.key("ArrowDown");
            focused(p, item("unfavorite"));
            p.key("ArrowDown");
            p.key("ArrowUp");
            focused(p, item("unfavorite"));
            p.key("Enter");
            closed(p, MENU);
            settled(p);
            assertEquals(List.of("favorite !g true", "favorite !g false"), svc.calls, "the arrows and Enter choose one");
        }
    }

    @Test
    void aServersMenuDoesWhatItSays() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("!!document.querySelector(" + quoted(row("!s")) + ")");
            p.click(menuButton("!s"));
            p.waitFor("!!document.querySelector('#menu')");
            assertEquals(labels(WindowViews.of(svc).list(windowId(p)).menu("!s")), shownLabels(p));
            assertEquals("false", p.eval("!!document.querySelector(" + quoted(item("read")) + ") || !!document.querySelector("
                    + quoted(item("leave")) + ")"), "nothing to read or leave as a server");
            pick(p, item("archive"));
            closed(p, MENU);
            settled(p);
            assertTrue(Present.of(svc.chat("!s")).archived());
        }
    }

    @Test
    void foldersAreMadeFilledRenamedAndDeleted() throws Exception {
        String hostile = "<img src=x onerror=\"window.__owned=1\">" + "x".repeat(10);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            WindowState place = WindowStates.shared().of(windowId(p));
            place.show(WindowState.View.FOLDERS);
            p.waitFor("!!document.querySelector('.list-action[data-id=newFolder]')");
            p.click(".list-action[data-id=newFolder]");
            p.waitFor("!!document.getElementById('ask-field')");
            focused(p, "#ask-field");
            pick(p, "#ask-confirm");
            p.waitFor("document.getElementById('ask-error')?.textContent === " + quoted(I18n.t("folders.dialog.nameNeeded")));
            assertTrue(svc.folders().isEmpty(), "a blank name makes nothing");
            p.type("#ask-field", hostile);
            pick(p, "#ask-confirm");
            closed(p, "#ask");
            assertEquals(hostile, folder(svc).name());
            String folderRow = "folder:" + folder(svc).id();
            p.waitFor("document.querySelector(" + quoted(row(folderRow) + " .title") + ")?.textContent === " + quoted(hostile));
            assertEquals("false", p.eval("!!document.querySelector('.rows img[src=x]') || !!window.__owned"), "a name is text");

            place.show(WindowState.View.INBOX);
            p.waitFor("!!document.querySelector(" + quoted(row("!g")) + ")");
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector(" + quoted(item("folders")) + ")");
            assertEquals("true", p.eval("(() => { const r = document.querySelector('#menu').getBoundingClientRect();"
                    + " return r.top >= 0 && r.left >= 0 && r.bottom <= innerHeight && r.right <= innerWidth; })()"),
                    "a menu asked for low in the window moves up into it");
            pick(p, item("folders"));
            focused(p, MENU + " .submenu .menu-item"); // the keyboard into the submenu opened
            String tick = item("folder:" + folder(svc).id());
            p.waitFor("!!document.querySelector(" + quoted(tick) + ")");
            assertEquals(hostile.substring(0, 40) + "…", p.text(tick + " .label"), "shortened in a menu, as text");
            assertEquals("false", p.eval("document.querySelector(" + quoted(tick) + ").getAttribute('aria-checked')"));
            pick(p, tick);
            closed(p, MENU);
            settled(p);
            assertTrue(folder(svc).chatKeys().contains("telegram:!g"), "ticked into it");

            place.openFolder(folder(svc).id());
            p.waitFor("!!document.querySelector(" + quoted(row("!g")) + ")");
            p.click(menuButton("!g"));
            pick(p, item("removeFromFolder"));
            closed(p, MENU);
            settled(p);
            assertFalse(folder(svc).chatKeys().contains("telegram:!g"), "out of the folder it's in");

            place.openFolder(null);
            p.waitFor("!!document.querySelector(" + quoted(row(folderRow)) + ")");
            p.click(menuButton(folderRow));
            pick(p, item("rename"));
            p.waitFor("document.getElementById('ask-field')?.value === " + quoted(hostile));
            p.eval("document.getElementById('ask-field').select()");
            p.type("#ask-field", "Oficina");
            p.key("Enter");
            closed(p, "#ask");
            assertEquals("Oficina", folder(svc).name());

            p.click(menuButton(folderRow));
            pick(p, item("delete"));
            p.waitFor("document.getElementById('ask-question')?.textContent === " + quoted(I18n.t("folders.dialog.confirmDelete", "Oficina")));
            focused(p, "#ask-cancel");
            pick(p, "#ask-cancel");
            closed(p, "#ask");
            assertEquals(1, svc.folders().size(), "no keeps it");
            p.click(menuButton(folderRow));
            pick(p, item("delete"));
            pick(p, "#ask-confirm");
            closed(p, "#ask");
            assertTrue(svc.folders().isEmpty(), "asked again, yes deletes it");
        }
    }

    @Test
    void aServersHeaderAndAFavoriteTileOfferTheCoresToo() throws Exception {
        Chat a = ListedService.chat("!a", Network.DISCORD, "#general", NOW.minusSeconds(10));
        a.setUnreadCount(3);
        a.setSpaceParents(java.util.Set.of("!s"));
        Chat b = ListedService.chat("!b", Network.DISCORD, "#memes", NOW.minusSeconds(20));
        b.setUnreadCount(1);
        b.setSpaceParents(java.util.Set.of("!s"));
        Present.of(svc.chat("!s")).setSpaceChildren(List.of("!a", "!b"));
        svc.put(a, b);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            WindowStates.shared().of(windowId(p)).openSpace("!s");
            String mark = ".list-action[data-id=markAllRead]";
            p.waitFor("document.querySelector(" + quoted(mark) + ")?.disabled === false");
            assertEquals(I18n.t("spaceChannels.markAllRead"), p.text(mark));
            p.click(mark);
            p.waitFor("document.querySelector(" + quoted(mark) + ")?.disabled === true");
            assertFalse(a.isUnread() || b.isUnread(), "every channel read");

            WindowStates.shared().of(windowId(p)).openSpace(null);
            svc.setFavorite("!g", true).get();
            String tile = ".favorites .tile[data-id=\"!g\"]";
            p.waitFor("!!document.querySelector(" + quoted(tile) + ")");
            p.rightClick(tile);
            p.waitFor("!!document.querySelector(" + quoted(item("unfavorite")) + ")");
            assertEquals(labels(WindowViews.of(svc).list(windowId(p)).menu("!g")), shownLabels(p), "a tile's menu is its row's");
            pick(p, item("unfavorite"));
            closed(p, MENU);
            settled(p);
            assertFalse(Present.of(svc.chat("!g")).favorite());
        }
    }

    @Test
    void aChoiceTheCoreRefusesIsSaidAndALateAnswerClosesNothing() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector(" + quoted(item("favorite")) + ")");
            svc.setFavorite("!g", true).get(); // favorited elsewhere, with the menu drawn
            pick(p, item("favorite"));
            p.waitFor("document.getElementById('error')?.textContent === " + quoted(I18n.t("menu.gone")));

            String work = svc.createFolder("Trabajo");
            svc.told();
            WindowStates.shared().of(windowId(p)).show(WindowState.View.FOLDERS);
            String folderRow = "folder:" + work;
            p.waitFor("!!document.querySelector(" + quoted(row(folderRow)) + ")");
            CompletableFuture<@Nullable String> held = new CompletableFuture<>();
            svc.renaming = held;
            p.click(menuButton(folderRow));
            pick(p, item("rename"));
            p.waitFor("!!document.getElementById('ask-field')");
            p.eval("document.getElementById('ask-field').select()");
            p.type("#ask-field", "Oficina");
            pick(p, "#ask-confirm");
            svc.renameAsked.await();
            p.key("Escape");
            closed(p, "#ask");
            p.click(menuButton(folderRow));
            pick(p, item("delete"));
            p.waitFor("document.getElementById('ask-question')?.textContent === " + quoted(I18n.t("folders.dialog.confirmDelete", "Trabajo")));
            held.complete(null);
            settled(p);
            assertEquals("Oficina", folder(svc).name(), "the core took the answer");
            assertEquals(I18n.t("folders.dialog.confirmDelete", "Trabajo"), p.text("#ask-question"), "and it closed nothing it didn't ask");
            pick(p, "#ask-cancel");
            closed(p, "#ask");

            CompletableFuture<@Nullable String> refused = new CompletableFuture<>();
            svc.renaming = refused;
            p.click(menuButton(folderRow));
            pick(p, item("rename"));
            p.waitFor("!!document.getElementById('ask-field')");
            pick(p, "#ask-confirm");
            p.key("Escape");
            closed(p, "#ask");
            refused.complete("Sin conexión");
            p.waitFor("document.getElementById('error')?.textContent.includes('Sin conexión')");
        }
    }

    @Test
    void aSheetClosesOnEscOrAClickOutside() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click("#new-chat");
            p.waitFor("document.getElementById('sheet')?.dataset.kind === 'NEW_CHAT'");
            p.key("Escape");
            closed(p, "#sheet");
            settled(p);
            assertEquals(Sheet.Kind.NONE, place(p).sheet().kind(), "Esc told the core");
            p.click("#new-chat");
            p.waitFor("!!document.getElementById('sheet')");
            p.clickAt(4, 4);
            closed(p, "#sheet");
            settled(p);
            assertEquals(Sheet.Kind.NONE, place(p).sheet().kind(), "a click outside told the core");

            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector('#menu')");
            p.key("Escape");
            closed(p, MENU);
            focused(p, menuButton("!g"));
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector('#menu')");
            p.clickAt(4, 4);
            closed(p, MENU);
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector('#menu')");
            p.key("Tab");
            closed(p, MENU);
            focused(p, menuButton("!g")); // Tab leaves the menu as Esc does, never to the page under it

            p.darkScheme(true);
            p.click(menuButton("!g"));
            p.waitFor("!!document.querySelector(" + quoted(item("leave")) + ")");
            double contrast = Double.parseDouble(Present.of(p.eval(CONTRAST + "(document.querySelector(" + quoted(item("leave")) + "))")));
            assertTrue(contrast >= 4.5, "a dangerous item reads on the dark menu: " + contrast);
            p.key("Escape");
            closed(p, MENU);
            p.darkScheme(false);

            String work = svc.createFolder("Trabajo");
            svc.told();
            WindowStates.shared().of(windowId(p)).show(WindowState.View.FOLDERS);
            String folderRow = "folder:" + work;
            p.waitFor("!!document.querySelector(" + quoted(row(folderRow)) + ")");
            p.click(menuButton(folderRow));
            pick(p, item("rename"));
            p.waitFor("!!document.getElementById('ask')");
            p.key("Escape");
            closed(p, "#ask");
            focused(p, menuButton(folderRow));
            p.click(menuButton(folderRow));
            pick(p, item("rename"));
            p.waitFor("!!document.getElementById('ask')");
            p.clickAt(4, 4);
            closed(p, "#ask");
            assertEquals("Trabajo", folder(svc).name(), "closing answers nothing");
        }
    }
}
