package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.WindowState;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ChatService;
import app.unichat.service.ListedService;
import app.unichat.service.OpeningService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static app.unichat.service.OpeningService.unread;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window opens and reads as the core does ({@code chatList.open}, {@code openChat}): it only tells which row. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebOpeningUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");

    private final OpeningService svc = new OpeningService();
    private final ManualLater later = new ManualLater();

    @BeforeEach
    void start() {
        WindowViews.start(svc, WindowStates.shared(), later, Clock.fixed(NOW, ZoneOffset.UTC)); // the core's timers run by hand
    }

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private void accounts() {
        svc.setAccounts(new Account("t", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null),
                new Account("d", Network.DISCORD, "Juegos", AccountStatus.CONNECTED, null));
    }

    private static Chat server(String id, String title, String... channels) {
        Chat s = ListedService.chat(id, Network.DISCORD, title, NOW.minusSeconds(60));
        s.setSpace(true);
        s.setSpaceChildren(List.of(channels));
        return s;
    }

    private static WindowState.Place place(WebPage p) throws java.io.IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p)).place();
    }

    private static String row(String id) {
        return ".rows .row[data-id=" + quoted(id) + "]";
    }

    private static void titled(WebPage p, String title) throws java.io.IOException, InterruptedException {
        p.waitFor("document.getElementById('chat-title').textContent === " + quoted(title));
    }

    private static void toasted(WebPage p, String text) throws java.io.IOException, InterruptedException {
        p.waitFor("document.getElementById('toast')?.textContent === " + quoted(text));
    }

    @Test
    void theChatOpenIsReadWhenTheWindowGetsTheFocus() throws Exception {
        accounts();
        svc.put(unread("!ana", Network.TELEGRAM, "Ana"), unread("!luis", Network.TELEGRAM, "Luis"));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(row("!ana"));
            titled(p, "Ana");
            assertEquals("!ana", place(p).chatId());
            assertFalse(app.unichat.Present.of(svc.chat("!ana")).isUnread(), "opened from the list, it's read");
            p.eval("dispatchEvent(new Event('blur'))");
            settled(p);
            app.unichat.Present.of(svc.chat("!ana")).setUnreadCount(3);
            svc.forgetCalls();
            p.eval("dispatchEvent(new Event('focus'))");
            settled(p);
            assertEquals(List.of("read !ana"), svc.calls("read"), "the window back in focus reads the chat it shows");
        }
    }

    @Test
    void aChatNotSyncedYetOpensWhenItArrivesOrIsSaidSlow() throws Exception {
        accounts();
        svc.put(unread("!ana", Network.TELEGRAM, "Ana"));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.eval("import('./contract.js').then(m => m.chatList_openChat('!new'))");
            toasted(p, I18n.t("main.openingChat"));
            svc.put(unread("!new", Network.TELEGRAM, "Nuevo"));
            titled(p, "Nuevo");
            assertEquals("!new", place(p).chatId());

            p.eval("import('./contract.js').then(m => m.chatList_openChat('!late'))");
            settled(p); // the core has it, waiting, before its timers run
            later.runAll();
            toasted(p, I18n.t("main.chatSlow"));
            svc.put(unread("!late", Network.TELEGRAM, "Tarde"));
            settled(p);
            assertEquals("!new", place(p).chatId(), "arriving afterwards, it opens nothing by surprise");
        }
    }

    @Test
    void aServerOpensOnItsChannelsAndOffersJoinAndAdd() throws Exception {
        accounts();
        svc.names("!srv", Map.of("!news", "#news"));
        svc.put(unread("!ana", Network.TELEGRAM, "Ana"), ListedService.chat("!general", Network.DISCORD, "#general", NOW),
                server("!srv", "Juegos", "!general", "!news"));
        svc.offer(Network.DISCORD, new ChatService.GroupOffer("g1", "Música"));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(row("!srv"));
            p.waitFor("document.querySelector(" + quoted(row("!news")) + ") !== null");
            assertEquals("!srv", place(p).spaceId());
            assertEquals(List.of("loadAll !srv"), svc.calls("loadAll"), "its channels asked of the bridge");
            p.click(row("!news"));
            toasted(p, I18n.t("spaces.joining", "#news"));
            assertEquals(List.of("join !news"), svc.calls("join"));
            svc.joinAsked(0).complete(null);
            svc.put(ListedService.chat("!news", Network.DISCORD, "#news", NOW));
            titled(p, "#news");

            p.click(".list-header .back");
            WindowStates.shared().of(windowId(p)).showNetwork(Network.DISCORD, null); // the web rail's networks are Task 9's
            // The Discord list drawn (Ana's gone), not the inbox's before it: a click while the rows move hits another.
            p.waitFor("document.querySelector(" + quoted(row("!ana")) + ") === null && document.querySelector("
                    + quoted(row("offer:g1")) + ") !== null");
            settled(p);
            p.click(row("offer:g1"));
            toasted(p, I18n.t("spaces.adding", "Música"));
            assertEquals(List.of("add g1"), svc.calls("add"));
        }
    }

    @Test
    void theArchiveWakesWhileShownAndAnArchivedChatOpensThere() throws Exception {
        accounts();
        Chat old = unread("!old", Network.DISCORD, "Viejo");
        old.setArchived(true);
        svc.put(unread("!ana", Network.TELEGRAM, "Ana"), old);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".rail [data-view=ARCHIVED]");
            p.waitFor("document.querySelector(" + quoted(row("!old")) + ") !== null");
            assertEquals(List.of("archiveOpen true"), svc.calls("archiveOpen"), "shown, the archive wakes");
            p.click(row("!old"));
            titled(p, "Viejo");
            assertTrue(svc.calls("archivedOpened").contains("archivedOpened !old"), "opened there, its server comes back");
            p.click(".rail [data-view=INBOX]");
            p.waitFor("document.querySelector(" + quoted(row("!ana")) + ") !== null");
            later.runAll();
            assertEquals(List.of("archiveOpen true", "archiveOpen false"), svc.calls("archiveOpen"), "left, it rests after a moment");
        }
    }
}
