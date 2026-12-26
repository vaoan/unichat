package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.TestPictures;
import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ListedService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window draws the chat list as the core does ({@code chatList}), and tells the core each choice. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebChatListUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final String PHOTO = "demo://ana-photo";

    /** The photo of Ana's row, given when the test says. */
    private final CompletableFuture<Path> photo = new CompletableFuture<>();
    private final ListedService svc = new ListedService() {
        @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
            return PHOTO.equals(url) ? photo : super.media(url, width, height);
        }
    };
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), new ManualLater(), Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private static Chat chat(String id, String title, int minutesAgo) {
        Chat c = ListedService.chat(id, Network.TELEGRAM, title, NOW.minusSeconds(60L * minutesAgo));
        c.setLastPreview("hola " + title);
        return c;
    }

    /**
     * Ana with two unread, Luis muted with one, a group with a mention, Eva read and pinned; Ana's photo is {@link #photo}
     * when {@code withPhoto} (asked of the core until the test gives it: a page waiting for it has a call on its way).
     */
    private void someChats(boolean withPhoto) {
        Chat ana = chat("!ana", "Ana Gómez", 1);
        ana.setUnreadCount(2);
        if (withPhoto) ana.setAvatarUrl(PHOTO);
        Chat luis = chat("!luis", "Luis", 2);
        luis.setUnreadCount(1);
        luis.setMuted(true);
        Chat group = chat("!grupo", "Familia", 3);
        group.setGroup(true);
        group.setUnreadCount(4);
        group.setMentionCount(1);
        group.setLastSenderName("Laura Pérez");
        Chat eva = chat("!eva", "Eva", 4);
        eva.setPinned(true);
        svc.setAccounts(new Account("t", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null));
        svc.put(ana, luis, group, eva);
    }

    private ChatList list(WebPage p) throws java.io.IOException, InterruptedException {
        return views.list(windowId(p));
    }

    private WindowState.Place place(WebPage p) throws java.io.IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p)).place();
    }

    /** Waits until the page's rows are the core's, in its order. */
    private void rowsAreTheCores(WebPage p) throws java.io.IOException, InterruptedException {
        List<String> ids = list(p).view().rows().stream().map(ChatList.Row::id).toList();
        p.waitFor("JSON.stringify([...document.querySelectorAll('.rows .row')].map(r => r.dataset.id)) === "
                + quoted(HeadlessChrome.JSON.writeValueAsString(ids)));
    }

    private static String row(String id) {
        return ".rows .row[data-id=" + quoted(id) + "]";
    }

    @Test
    void aRowShowsWhatTheCoreDrew() throws Exception {
        someChats(true);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            rowsAreTheCores(p);
            for (ChatList.Row r : list(p).view().rows()) {
                JsonNode drawn = HeadlessChrome.JSON.readTree(Present.of(p.eval("(() => { const e = document.querySelector("
                        + quoted(row(r.id())) + "); const t = s => e.querySelector(s)?.textContent ?? null;"
                        + " return JSON.stringify({title: t('.title'), stamp: t('.stamp'), preview: t('.preview'), badge: t('.badge'),"
                        + " label: e.getAttribute('aria-label'), muted: e.querySelector('.mark.muted') !== null,"
                        + " pinned: e.querySelector('.mark.pinned') !== null}); })()")));
                assertEquals(r.title(), drawn.path("title").asText(), r.id());
                assertEquals(r.stamp(), drawn.path("stamp").asText(), r.id());
                assertEquals(r.preview(), drawn.path("preview").asText(), r.id());
                ChatList.Badge b = r.badge();
                assertEquals(b == null ? null : b.text(), drawn.path("badge").isNull() ? null : drawn.path("badge").asText(), r.id());
                assertEquals(r.a11y(), drawn.path("label").asText(), "what a screen reader says: " + r.id());
                assertEquals(r.marks().muted(), drawn.path("muted").asBoolean(), r.id());
                assertEquals(r.marks().pinned(), drawn.path("pinned").asBoolean(), r.id());
            }
            ChatList.Row ana = list(p).view().rows().stream().filter(r -> r.id().equals("!ana")).findFirst().orElseThrow();
            assertEquals(ana.picture().initials(), p.text(row("!ana") + " .initials"), "the initials until the photo comes");
            assertEquals("0", p.eval("String(document.querySelectorAll(" + quoted(row("!ana") + " img") + ").length)"));
            Path file = TestPictures.still(Files.createTempDirectory("photo").resolve("ana.png"), "png", 88, 88);
            photo.complete(file);
            p.waitFor("(() => { const i = document.querySelector(" + quoted(row("!ana") + " img") + ");"
                    + " return i !== null && i.complete && i.naturalWidth === 88; })()");
            assertEquals("0", p.eval("String(document.querySelectorAll(" + quoted(row("!ana") + " .initials") + ").length)"));
        }
    }

    @Test
    void theFiltersShowTheCoresLists() throws Exception {
        someChats(false);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            List<ChatList.Choice> filters = list(p).view().filters();
            for (ChatList.Choice c : filters) {
                assertEquals(c.label(), p.text(".filters .choice[data-id=" + quoted(c.id()) + "]"));
                assertEquals(c.a11y(), p.eval("document.querySelector(" + quoted(".filters .choice[data-id=" + quoted(c.id()) + "]")
                        + ").getAttribute('aria-label')"));
            }
            p.click(".filters .choice[data-id=" + quoted("view:UNREAD") + "]");
            p.waitFor("document.querySelector(" + quoted(".filters .choice[data-id=" + quoted("view:UNREAD") + "]")
                    + ").getAttribute('aria-pressed') === 'true'");
            assertEquals(WindowState.View.UNREAD, place(p).view());
            rowsAreTheCores(p);
            assertTrue(list(p).view().rows().stream().noneMatch(r -> r.id().equals("!eva")), "the core's unread: Eva's read");
        }
    }

    @Test
    void eachViewHasItsTitleAndEmptyState() throws Exception {
        someChats(false);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String inbox = list(p).view().title();
            assertEquals(inbox, p.text("#list-title"));
            p.click(".rail [data-id=\"view:ARCHIVED\"]");
            // The core's list is read once the page has moved: read at the click, it may still be the inbox's.
            p.waitFor("document.getElementById('list-title').textContent !== " + quoted(inbox));
            ChatList.ChatListView archived = list(p).view();
            p.waitFor("document.getElementById('list-title').textContent === " + quoted(archived.title()));
            p.waitFor("document.querySelector('.empty')?.textContent === " + quoted(archived.empty()));
            assertEquals(WindowState.View.ARCHIVED, place(p).view());
        }
    }

    @Test
    void favoritesShowAsTilesWithMoreForTheRest() throws Exception {
        List<Chat> favorites = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Chat c = chat("!fav" + i, "Favorito " + i, i + 1);
            c.setFavorite(true);
            favorites.add(c);
        }
        svc.put(favorites.toArray(Chat[]::new));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            var _ = p.eval("document.querySelector('.shell').style.gridTemplateColumns = '9rem 260px 1fr'");
            List<ChatList.Tile> tiles = list(p).view().favorites();
            assertEquals(6, tiles.size());
            p.waitFor("document.querySelector('.favorites .more') !== null");
            // One look at the row (its tiles follow its width as it settles): the tiles shown, then "+N".
            JsonNode row = HeadlessChrome.JSON.readTree(Present.of(p.eval("JSON.stringify([...document.querySelectorAll('.favorites .tile')]"
                    + ".map(t => ({id: t.dataset.id ?? null, label: t.getAttribute('aria-label'), name: t.querySelector('.name')?.textContent,"
                    + " count: t.querySelector('.count')?.textContent ?? null})))")));
            int shown = row.size() - 1;
            assertTrue(shown > 0 && shown < tiles.size(), "a 260 px list cuts the row: " + row);
            for (int i = 0; i < shown; i++) {
                assertEquals(tiles.get(i).rowId(), row.get(i).path("id").asText());
                assertEquals(tiles.get(i).a11y(), row.get(i).path("label").asText());
                assertEquals(tiles.get(i).name(), row.get(i).path("name").asText());
            }
            JsonNode more = row.get(shown);
            assertEquals(tiles.get(shown).moreA11y(), more.path("label").asText(), "named as the core names the first one cut");
            assertEquals("+" + (tiles.size() - shown), more.path("count").asText());
            p.click(".favorites .more");
            p.waitFor("document.querySelector('.favorites .more') === null");
            settled(p);
            assertEquals(WindowState.View.FAVORITES, place(p).view(), "the rest are the favorites' list");
        }
    }

    @Test
    void theSearchFindsAndClears() throws Exception {
        someChats(false);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.type("#search", "lu");
            p.waitFor("document.querySelectorAll('.rows .row').length === 1");
            settled(p);
            assertEquals("lu", place(p).search());
            rowsAreTheCores(p);
            p.click("#search-clear");
            p.waitFor("document.getElementById('search').value === '' && document.querySelectorAll('.rows .row').length === 4");
            settled(p);
            assertEquals("", place(p).search());
            p.click("#new-chat");
            p.waitFor("document.querySelector('#sheet[data-kind=NEW_CHAT]') !== null");
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.NEW_CHAT, null, ""), place(p).sheet());
            p.click("#sheet-close");
            p.waitFor("document.getElementById('sheet') === null");
            settled(p);
            assertEquals(WindowState.Sheet.NONE, place(p).sheet());
        }
    }

    @Test
    void anEmptyInboxOffersRecoverFromTheCloud() throws Exception {
        svc.bridged(true);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            views.useSession(new app.unichat.service.FakeSession(new app.unichat.service.FakeCloud())); // after the core's start, which gives the demo's session; a cloud the recover page can draw
            p.open(WebSteps.page(core));
            p.waitFor("document.getElementById('recover') !== null");
            ChatList.ChatListView v = list(p).view();
            assertTrue(v.offersRecover());
            assertEquals(v.empty(), p.text(".empty"));
            p.click("#recover");
            p.waitFor("document.querySelector('#settings[data-page=recover]') !== null");
            assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.SETTINGS, null, "recover"), place(p).sheet());
        }
    }

    /** Review Focus 5: what strangers write reaches the page as text, never as markup. */
    @Test
    void aStrangersNamesAreTextEverywhere() throws Exception {
        String title = "<img src=x onerror=\"window.bad=1\">";
        Chat c = chat("!bad", title, 1);
        String bold = "<b onmouseover=\"window.bad=2\">x</b>";
        c.setLastPreview(bold + "y".repeat(300 - bold.length()));
        c.setFavorite(true);
        svc.put(c);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            ChatList.Row r = list(p).view().rows().getFirst();
            assertEquals(title, p.text(row("!bad") + " .title"));
            assertEquals(r.preview(), p.text(row("!bad") + " .preview"));
            assertEquals(300, c.lastPreview().length());
            p.waitFor("document.querySelector('.favorites .tile[data-id=\"!bad\"] .name') !== null");
            assertEquals(list(p).view().favorites().getFirst().name(), p.text(".favorites .tile .name"));
            assertEquals("0", p.eval("String(document.querySelectorAll('.chats img, .chats b').length)"), "no element from their text");
            assertEquals("undefined", p.eval("typeof window.bad"));
        }
    }
}
