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
import app.unichat.support.I18n;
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
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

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
    private static final String EVA_PHOTO = "demo://eva-photo";
    /** A function of the page: an element's text against what is drawn under it, as WCAG measures contrast. */
    private static final String CONTRAST = "(e => { const rgba = c => { const x = document.createElement('canvas').getContext('2d');"
            + " x.fillStyle = c; x.fillRect(0, 0, 1, 1); return [...x.getImageData(0, 0, 1, 1).data]; };"
            + " const lum = c => rgba(c).slice(0, 3).map(v => v / 255).map(v => v <= 0.03928 ? v / 12.92 : ((v + 0.055) / 1.055) ** 2.4)"
            + ".reduce((s, v, i) => s + v * [0.2126, 0.7152, 0.0722][i], 0);"
            + " let under = e; while (under && rgba(getComputedStyle(under).backgroundColor)[3] === 0) under = under.parentElement;"
            + " const canvas = () => { const d = document.body.appendChild(document.createElement('div')); d.style.background = 'Canvas';"
            + " const c = getComputedStyle(d).backgroundColor; d.remove(); return c; };"
            + " const fg = lum(getComputedStyle(e).color), bg = lum(under ? getComputedStyle(under).backgroundColor : canvas());"
            + " return String((Math.max(fg, bg) + 0.05) / (Math.min(fg, bg) + 0.05)); })";

    /** The photo of Ana's row, given when the test says. */
    private final CompletableFuture<Path> photo = new CompletableFuture<>();
    /** Eva's photo as the core answers each time it's asked: the n-th answer, the last one for every ask after. */
    private final List<CompletableFuture<Path>> evaPhotos = new CopyOnWriteArrayList<>();
    private final AtomicInteger evaAsked = new AtomicInteger();
    private final ListedService svc = new ListedService() {
        @Override public CompletableFuture<Path> media(@Nullable String url, int width, int height) {
            if (EVA_PHOTO.equals(url)) return evaPhotos.get(Math.min(evaAsked.incrementAndGet(), evaPhotos.size()) - 1);
            return PHOTO.equals(url) ? photo : super.media(url, width, height);
        }
    };
    /** When the core tells what it holds back a moment (a setting changed): the test says. */
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.fixed(NOW, ZoneOffset.UTC));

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

    /**
     * The sheet was centred, so it moved up as its contents arrived, and its close button with it: a click aimed at the
     * button as the sheet opened landed beside it (theSearchFindsAndClears, now and then, under load). Its top stays put
     * however tall it grows.
     */
    @Test
    void aSheetsCloseButtonStaysPutAsItsContentsArrive() throws Exception {
        someChats(false);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click("#new-chat");
            p.waitFor("document.querySelector('#sheet[data-kind=NEW_CHAT]') !== null");
            settled(p);
            // the sheet's top and width, and the button within it: the page around may still be taking its width (seen 15 px off in full runs)
            String at = "(() => { const s = document.getElementById('sheet').getBoundingClientRect();"
                    + " const r = document.getElementById('sheet-close').getBoundingClientRect();"
                    + " return s.top + ',' + s.width + ',' + (r.top - s.top) + ',' + (s.right - r.right); })()";
            String before = p.eval(at);
            var _ = p.eval("(() => { const more = document.createElement('div'); more.style.height = '20rem';"
                    + " more.textContent = 'x'.repeat(60); more.style.whiteSpace = 'nowrap';"
                    + " document.getElementById('sheet').append(more); })()"); // more arrived, taller and with a long line in it
            assertEquals(before, p.eval(at), "the close button is where it was");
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

    /** Eva, read and pinned, with her photo at {@link #EVA_PHOTO} as {@link #evaPhotos} answer. */
    private void evaWithAPhoto() {
        Chat eva = chat("!eva", "Eva", 4);
        eva.setPinned(true);
        eva.setAvatarUrl(EVA_PHOTO);
        svc.setAccounts(new Account("t", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null));
        svc.put(eva);
    }

    private static Path picture(String name) throws java.io.IOException {
        return TestPictures.still(Files.createTempDirectory("photo").resolve(name), "png", 88, 88);
    }

    /** Counts, in the page, the photos the core has answered ({@code window.mediaAnswered}). */
    private static final String MEDIA_ANSWERS = "window.mediaAnswered = 0; { const real = window.fetch; window.fetch = async (u, o) => {"
            + " try { return await real(u, o); } finally { if (String(o?.body ?? '').includes('\"method\":\"media\"')) window.mediaAnswered++; } }; }";

    /** A file named as a picture whose bytes aren't one: the browser fails to show it. */
    private static Path broken() throws java.io.IOException {
        return Files.writeString(Files.createTempDirectory("photo").resolve("broken.png"), "not a picture");
    }

    private static String photoShown(String id) {
        return "(() => { const i = document.querySelector(" + quoted(row(id) + " img") + "); return i !== null && i.complete && i.naturalWidth === 88; })()";
    }

    /** A photo the core failed to fetch isn't failed for good: the row seen again asks for it again. */
    @Test
    void aPhotoThatFailedIsAskedAgainWhenTheRowComesBack() throws Exception {
        evaPhotos.add(CompletableFuture.failedFuture(new java.io.IOException("offline")));
        evaPhotos.add(CompletableFuture.completedFuture(picture("eva.png")));
        evaWithAPhoto();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(MEDIA_ANSWERS);
            ready(p, core);
            p.waitFor("window.mediaAnswered === 1");
            settled(p);
            assertEquals(1, evaAsked.get(), "asked once, and it failed");
            p.click(".rail [data-id=\"view:ARCHIVED\"]");
            p.waitFor("document.querySelector(" + quoted(row("!eva")) + ") === null");
            p.click(".rail [data-id=\"rail:inbox\"]");
            p.waitFor(photoShown("!eva"));
            assertEquals(2, evaAsked.get());
        }
    }

    /**
     * A photo's address that stops working (the core forgets a handle after an hour unused, past its limit, or when the
     * window goes) is asked for again, once: a new answer shows, one that fails too leaves the initials, with no loop.
     */
    @Test
    void aPhotoThatStopsLoadingIsAskedAgainOnce() throws Exception {
        evaPhotos.add(CompletableFuture.completedFuture(broken()));
        evaPhotos.add(CompletableFuture.completedFuture(picture("eva.png")));
        evaWithAPhoto();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor(photoShown("!eva"));
            assertEquals(2, evaAsked.get(), "the address that failed, then a new one");
        }
    }

    @Test
    void aPhotoThatNeverLoadsIsAskedAgainOnlyOnce() throws Exception {
        evaPhotos.add(CompletableFuture.completedFuture(broken()));
        evaWithAPhoto();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(MEDIA_ANSWERS);
            ready(p, core);
            p.waitFor("window.mediaAnswered === 2 && document.querySelector(" + quoted(row("!eva") + " img") + ") === null && document.querySelector("
                    + quoted(row("!eva") + " .initials") + ") !== null && document.documentElement.dataset.calls === '0'");
            assertEquals(2, evaAsked.get(), "asked again once, never round and round");
        }
    }

    /** Each mark is a glyph of its own, named by the core's text; the network's badge shows the core's letter on its colour. */
    @Test
    void eachMarkAndTheNetworksBadgeShow() throws Exception {
        someChats(false);
        Chat eva = java.util.Objects.requireNonNull(svc.chat("!eva"));
        eva.setReminderAt(NOW.plusSeconds(3600));
        eva.setMuted(true);
        svc.put(eva);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            rowsAreTheCores(p);
            p.waitFor("document.querySelectorAll(" + quoted(row("!eva") + " .mark") + ").length === 3");
            JsonNode marks = HeadlessChrome.JSON.readTree(Present.of(p.eval("JSON.stringify([...document.querySelectorAll("
                    + quoted(row("!eva") + " .mark") + ")].map(m => ({kind: m.classList[1], glyph: m.textContent, title: m.title,"
                    + " hidden: m.getAttribute('aria-hidden'), seen: m.getBoundingClientRect().width > 0})))")));
            assertEquals(3, marks.size());
            java.util.Set<String> glyphs = new java.util.HashSet<>();
            for (JsonNode m : marks) {
                String kind = m.path("kind").asText();
                assertEquals(I18n.t("a11y." + kind), m.path("title").asText(), "named as the core names it: " + kind);
                assertTrue(m.path("seen").asBoolean(), kind + " is drawn");
                assertEquals("true", m.path("hidden").asText(), "the row's own text says it already");
                assertTrue(!m.path("glyph").asText().isBlank() && glyphs.add(m.path("glyph").asText()), "a glyph of its own: " + marks);
            }
            ChatList.Row r = list(p).view().rows().stream().filter(x -> x.id().equals("!eva")).findFirst().orElseThrow();
            assertEquals(Network.TELEGRAM, r.picture().network(), "badges are on");
            JsonNode drawn = HeadlessChrome.JSON.readTree(Present.of(p.eval("(() => { const n = document.querySelector("
                    + quoted(row("!eva") + " .picture .network") + "); const b = n.getBoundingClientRect();"
                    + " return JSON.stringify({text: n.textContent, seen: b.width > 0 && b.height > 0, colour: n.style.getPropertyValue('--network')}); })()")));
            assertEquals(Network.TELEGRAM.badgeLetter(), drawn.path("text").asText(), "the network's letter, as the core gives it");
            assertEquals(Network.TELEGRAM.color(), drawn.path("colour").asText(), "on its colour, as the core gives it");
            assertTrue(drawn.path("seen").asBoolean(), "the badge is drawn");
        }
    }

    /** With the core's high contrast (or the system's, or forced colours) nothing in a row is dimmed, and an account's tag reads. */
    @Test
    void highContrastDimsNothingAndTheAccountsTagReads() throws Exception {
        app.unichat.api.Preferences before = app.unichat.api.Core.preferences();
        app.unichat.api.Core.use(new app.unichat.api.MemoryPreferences(Files.createTempDirectory("prefs")));
        try {
            someChats(false);
            Chat eva = java.util.Objects.requireNonNull(svc.chat("!eva"));
            eva.setMuted(true);
            eva.setAccountId("t2");
            svc.setAccounts(new Account("t", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null),
                    new Account("t2", Network.TELEGRAM, "Trabajo", AccountStatus.CONNECTED, null));
            svc.put(eva);
            try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
                ready(p, core);
                p.waitFor("document.querySelector(" + quoted(row("!eva") + " .account") + ") !== null");
                double tag = Double.parseDouble(Present.of(p.eval(CONTRAST + "(document.querySelector(" + quoted(row("!eva") + " .account") + "))")));
                assertTrue(tag >= 4.5, "an account's tag reads on any colour: " + tag);
                String dimmed = "JSON.stringify([...document.querySelectorAll('.row .preview, .row .stamp, .row .mark, .row-menu, .rail .below .rail-button')]"
                        + ".filter(e => getComputedStyle(e).opacity !== '1').map(e => e.className))";
                app.unichat.api.Core.preferences().setHighContrast(app.unichat.api.Preferences.Mode.ON);
                later.runAll(); // the core tells the window its look
                p.waitFor("document.documentElement.dataset.contrast === 'ON'");
                assertEquals("[]", p.eval(dimmed), "the core's high contrast");
                app.unichat.api.Core.preferences().setHighContrast(app.unichat.api.Preferences.Mode.SYSTEM);
                later.runAll();
                p.waitFor("document.documentElement.dataset.contrast === 'SYSTEM'");
                p.media("prefers-contrast", "more");
                assertEquals("[]", p.eval(dimmed), "the system's");
                p.media("forced-colors", "active");
                assertEquals("[]", p.eval(dimmed), "forced colours");
            }
        } finally {
            app.unichat.api.Core.use(before);
        }
    }
}
