package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import com.fasterxml.jackson.databind.JsonNode;
import java.net.URI;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static app.unichat.web.WebSteps.page;
import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.until;
import static app.unichat.web.WebSteps.windowId;

/**
 * The web window on a core alone, in a Chrome of the test's own: it shows what the core gives it and tells the core
 * what the person did, and comes back where it was. Every answer is checked against the contract ({@code ?check}).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebShellUiTest {
    private final MockChatService svc = new MockChatService();

    @AfterEach
    void clean() {
        WindowStates states = WindowStates.shared();
        for (Chat c : svc.chats()) states.of("test").setDraft(c.id(), "");
        states.flush();
        Settings.get().clearSession();
    }

    /** A message the core gives this window (it can show notices and had the focus last) is shown by the browser. */
    @Test
    void aNoticeFromTheCoreIsShown() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        Chat quiet = scripted.chats().stream().filter(c -> !c.archived() && !c.muted() && !c.space() && !c.bridgeBot()).findFirst().orElseThrow();
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.getElementById('allow-notices') !== null");
            p.grant("notifications");
            p.waitFor("document.documentElement.dataset.notices === 'granted' && document.getElementById('allow-notices') === null");
            // What the browser shows, kept for the test: the page builds notices as the browser has them.
            p.eval("window.shown = []; window.Notification = class { constructor(title, o) { window.shown.push({title, body: o.body, tag: o.tag}); }"
                    + " close() { window.shown.push({closed: true}); } }; 0");
            p.eval("window.dispatchEvent(new Event('focus')); 0");
            settled(p);
            scripted.receive(quiet.id(), "hola");
            p.waitFor("window.shown.length === 1 && window.shown[0].body === 'hola' && window.shown[0].tag === " + quoted(quiet.id()));
        }
    }

    /** A notice's click opens its chat as the core opens one from outside the list: a server's channel inside its server. */
    @Test
    void aNoticesClickOpensAChannelInsideItsServer() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        String channel = "!srv-memes:demo";
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.getElementById('allow-notices') !== null");
            p.grant("notifications");
            p.waitFor("document.documentElement.dataset.notices === 'granted' && document.getElementById('allow-notices') === null");
            // The notices the page builds, kept so the test can click one as the person would.
            p.eval("window.shown = []; window.Notification = class { constructor(title, o) { this.tag = o.tag; window.shown.push(this); }"
                    + " close() {} }; 0");
            p.eval("window.dispatchEvent(new Event('focus')); 0");
            settled(p);
            scripted.receive(channel, "hola");
            p.waitFor("window.shown.some(n => n.tag === " + quoted(channel) + ")");
            p.eval("window.shown.find(n => n.tag === " + quoted(channel) + ").onclick(); 0");
            p.waitFor("document.getElementById('chat-title').textContent === '#memes'");
            settled(p);
            WindowState.Place place = WindowStates.shared().of(windowId(p)).place();
            assertEquals(channel, place.chatId());
            assertEquals("!server:demo", place.spaceId(), "inside its server, so it's clear where it came from");
        }
    }

    /** The page's title carries the unread count as the core says it, and follows it. */
    @Test
    void theTitleCarriesTheCoresCount() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        Chat read = scripted.chats().stream().filter(c -> !c.archived() && !c.muted() && !c.space() && !c.bridgeBot()
                && !c.lowPriority() && !c.isUnread()).findFirst().orElseThrow();
        int unread = app.unichat.service.UnreadCount.of(scripted.chats());
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.title === " + quoted(app.unichat.service.WindowSignals.title(unread)));
            scripted.receive(read.id(), "hola");
            p.waitFor("document.title === " + quoted(app.unichat.service.WindowSignals.title(unread + 1)));
        }
    }

    @Test
    void itListsTheCoresChats() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            List<String> rows = app.unichat.service.WindowViews.of(svc).list(windowId(p)).view().rows().stream()
                    .map(app.unichat.api.ChatList.Row::id).toList();
            p.waitFor("JSON.stringify([...document.querySelectorAll('.rows .row')].map(r => r.dataset.id)) === "
                    + quoted(HeadlessChrome.JSON.writeValueAsString(rows)));
            assertEquals(WebSteps.inboxChats(svc).getFirst().title(), p.text(WebSteps.CHAT_ROW + " .title"));
        }
    }

    @Test
    void aChatOpensAndWhatsSentReachesTheCoreAndComesBack() throws Exception {
        Chat first = WebSteps.inboxChats(svc).getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            p.waitFor("document.querySelectorAll('#messages .message').length === " + svc.messages(first.id()).size());
            p.screenshot(java.nio.file.Path.of("target", "web-shell.png")); // what it looks like, for whoever changes it
            p.type("#text", "hola desde la web");
            p.key("Enter");
            p.waitFor("document.querySelector('#messages .message:last-child .body')?.textContent === 'hola desde la web'");
            assertEquals("hola desde la web", svc.messages(first.id()).getLast().body(), "the core has it");
            assertEquals("", p.eval("document.getElementById('text').value"), "the box empties");
        }
    }

    /** A send the core refuses says why, and what was written stays in the box and in the chat's draft. */
    @Test
    void aSendThatFailsKeepsWhatWasWritten() throws Exception {
        MockChatService refusing = new MockChatService() {
            @Override
            public java.util.concurrent.CompletableFuture<Void> sendText(String chatId, String text, @Nullable String replyToId) {
                return java.util.concurrent.CompletableFuture.failedFuture(new IllegalStateException("offline"));
            }
        };
        Chat first = WebSteps.inboxChats(refusing).getFirst();
        try (CoreAlone core = CoreAlone.start(refusing); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            p.type("#text", "hola");
            p.key("Enter");
            p.waitFor("document.getElementById('error') !== null");
            settled(p);
            assertEquals("hola", p.eval("document.getElementById('text').value"), "the box keeps it");
            assertEquals("hola", WindowStates.shared().of("test").draft(first.id()), "and so does the draft");
        }
    }

    /** The chat list's view ({@code lists}) and a chat's messages ({@code timeline}) watched (WebSteps.WATCH). */
    private static final String WATCHED = WebSteps.WATCH + "window.lists = watch('chatList', 'view'); window.timeline = watch('chat', 'messages'); window.everyChat = watch('chat', 'chats');";

    /** How many times the page has heard the chat list's news. */
    private static int heardList(WebPage p) throws java.io.IOException, InterruptedException {
        return app.unichat.Present.of(app.unichat.support.Numbers.intOf(app.unichat.Present.of(p.eval("String(window.heard.chatList ?? 0)"))));
    }

    /** Chats of {@code s} that count as unread when a message arrives, and are read now: rows of the inbox of their own. */
    private static List<Chat> readChats(app.unichat.service.ScriptedChatService s) {
        return WebSteps.inboxChats(s).stream().filter(c -> !c.muted() && !c.bridgeBot() && !c.lowPriority()
                && !c.isUnread()).toList();
    }

    /**
     * {@code times} messages arrive in {@code busy}, then one in {@code marker}; gives back once the page shows the title
     * the last one makes, which the core says after every change before it: the page has heard them all.
     */
    private static void burst(WebPage p, app.unichat.service.ScriptedChatService s, Chat busy, Chat marker, int times)
            throws java.io.IOException, InterruptedException {
        for (int i = 0; i < times; i++) s.receive(busy.id(), "hola " + i);
        s.receive(marker.id(), "y aquí");
        p.waitFor("document.title === " + quoted(app.unichat.service.WindowSignals.title(app.unichat.service.UnreadCount.of(s.chats()))));
    }

    /**
     * The list comes to show {@code c}'s unread count as the core has it: the row is the core's drawing, redrawn a moment
     * after the change (`service/ListChanges`), so it's waited for, not read at once.
     */
    private static void showsNewest(WebPage p, app.unichat.service.ScriptedChatService s, Chat c) throws java.io.IOException, InterruptedException {
        Chat newest = java.util.Objects.requireNonNull(s.chat(c.id()));
        p.waitFor("document.querySelector(" + quoted(".rows .row[data-id=" + quoted(c.id()) + "] .badge") + ")?.textContent === "
                + quoted(String.valueOf(newest.unreadCount())));
    }

    /**
     * A burst of changes (a sync at start changes the list dozens of times a second) has the page ask for the list one
     * call at a time, never once each (each answer is megabytes for a big account), and it ends showing the newest.
     */
    @Test
    void aBurstOfChangesAsksForTheListOneAtATimeAndShowsTheNewest() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        List<Chat> read = readChats(scripted);
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED);
            ready(p, core);
            settled(p);
            var _ = p.eval("Object.assign(window.lists, {holding: true, most: 0}) && 0");
            int before = heardList(p);
            burst(p, scripted, read.get(0), read.get(1), 20);
            p.waitFor("window.heard.chatList > " + before); // told a moment after the change (service/ListChanges)
            assertEquals("1", p.eval("String(window.lists.most)"), "one list on its way, however many changes");
            var _ = p.eval("window.lists.release()");
            settled(p);
            showsNewest(p, scripted, read.get(0));
            assertEquals("1", p.eval("String(window.lists.most)"));
        }
    }

    /** A change heard while the page asks for its first list (at sign-in, mid-sync) waits for it and asks once more. */
    @Test
    void aChangeWhileTheFirstListIsOnItsWayAsksAgainAfterIt() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        List<Chat> read = readChats(scripted);
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED + "window.lists.holding = true;");
            p.open(page(core));
            p.waitFor("window.lists.asked === 1");
            int before = heardList(p);
            burst(p, scripted, read.get(0), read.get(1), 3);
            p.waitFor("window.heard.chatList > " + before);
            assertEquals("1", p.eval("String(window.lists.most)"), "the first list and the change's: one at a time");
            var _ = p.eval("window.lists.release()");
            settled(p);
            showsNewest(p, scripted, read.get(0));
        }
    }

    /** A list that fails on its way is said, and a change heard meanwhile still asks again: the newest is shown. */
    @Test
    void aListThatFailsStillAsksAgainForAChangeHeardMeanwhile() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        List<Chat> read = readChats(scripted);
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED);
            ready(p, core);
            settled(p);
            var _ = p.eval("Object.assign(window.lists, {holding: true, failNext: true}) && (window.expectingFailure = true) && 0");
            int before = heardList(p);
            burst(p, scripted, read.get(0), read.get(1), 3);
            p.waitFor("window.heard.chatList > " + before + " && window.lists.held.length === 1"); // the list that will fail, on its way
            int during = heardList(p);
            burst(p, scripted, read.get(0), read.get(1), 1);
            p.waitFor("window.heard.chatList > " + during); // a change heard meanwhile
            var _ = p.eval("window.lists.release()");
            settled(p);
            assertEquals("[\"the list failed on its way\"]", p.eval("JSON.stringify(window.reported)"));
            showsNewest(p, scripted, read.get(0));
            assertNull(p.text("#error"), "said, and gone once a list came");
        }
    }

    /** The first list failing at sign-in is said on the page, as a call the person made would be. */
    @Test
    void aFirstListThatFailsIsSaid() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED + "window.lists.failNext = true; window.expectingFailure = true;");
            p.open(page(core));
            p.waitFor("document.querySelector('.shell') !== null && document.documentElement.dataset.calls === '0'");
            assertEquals("the list failed on its way", p.text("#error"));
            assertEquals("[\"the list failed on its way\"]", p.eval("JSON.stringify(window.reported)"));
        }
    }

    /** A chat's messages asked for again before another chat was opened never show under the other one. */
    @Test
    void messagesOfTheChatLeftNeverShowUnderTheOneOpened() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        List<Chat> read = readChats(scripted);
        Chat left = read.get(0);
        Chat opened = read.get(1);
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED);
            ready(p, core);
            p.click(".rows .row[data-id=" + quoted(left.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(left.title()));
            settled(p);
            var _ = p.eval("window.timeline.holding = true");
            scripted.receive(left.id(), "solo en la que se deja"); // its messages are asked for again, and held
            p.waitFor("window.timeline.held.length === 1");
            p.click(".rows .row[data-id=" + quoted(opened.id()) + "]");
            p.waitFor("window.timeline.held.length === 2"); // the chat opened's own, held too
            var _ = p.eval("window.timeline.release(true)"); // the one left comes back last
            settled(p);
            showsItsOwn(p, scripted, opened);
        }
    }

    /** Two chats opened one after the other: the first one's messages, come back last, never show under the second. */
    @Test
    void theFirstOfTwoChatsOpenedNeverShowsUnderTheSecond() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        List<Chat> read = readChats(scripted);
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED);
            ready(p, core);
            settled(p);
            var _ = p.eval("window.timeline.holding = true");
            p.click(".rows .row[data-id=" + quoted(read.get(0).id()) + "]");
            p.waitFor("window.timeline.held.length === 1");
            p.click(".rows .row[data-id=" + quoted(read.get(1).id()) + "]");
            p.waitFor("window.timeline.held.length === 2");
            var _ = p.eval("window.timeline.release(true)"); // the first comes back last
            settled(p);
            showsItsOwn(p, scripted, read.get(1));
        }
    }

    /** The chat open is {@code c}, with its own messages, none of another's. */
    private static void showsItsOwn(WebPage p, app.unichat.service.ScriptedChatService s, Chat c) throws java.io.IOException, InterruptedException {
        assertEquals(c.title(), p.text("#chat-title"));
        List<String> bodies = s.messages(c.id()).stream().map(app.unichat.model.Message::body).toList();
        String shown = p.eval("JSON.stringify([...document.querySelectorAll('#messages .message .body')].map(b => b.textContent))");
        assertEquals(HeadlessChrome.JSON.valueToTree(bodies).toString(), shown, "its own messages");
    }

    /** What is typed reaches the core in the order typed, however its answers come back: the last keystroke wins. */
    @Test
    void draftsReachTheCoreInTheOrderTyped() throws Exception {
        Chat first = WebSteps.inboxChats(svc).getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            settled(p);
            var _ = p.eval("""
                    (() => {
                      window.__answered = 0;
                      const real = window.fetch;
                      window.fetch = async (url, init) => {
                        const draft = String(init?.body ?? '').includes('"setDraft"');
                        if (draft && !window.__holding) {
                          window.__holding = true;
                          await new Promise(r => { window.__release = r; });
                        }
                        const answer = await real(url, init);
                        if (draft) window.__answered++;
                        return answer;
                      };
                    })()""");
            p.type("#text", "a"); // its draft is held on its way
            p.type("#text", "b");
            var _ = p.eval("window.__release()");
            p.waitFor("window.__answered === 2");
            assertEquals("ab", WindowStates.shared().of("test").draft(first.id()), "the last keystroke's, never an earlier one");
        }
    }

    @Test
    void whatAStrangerWritesIsShownAsTextNeverAsMarkup() throws Exception {
        Chat first = WebSteps.inboxChats(svc).getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.querySelectorAll('#messages .message').length > 0");
            var _ = svc.sendText(first.id(), "<img src=x onerror=\"document.body.dataset.owned='yes'\">", null);
            p.waitFor("document.querySelector('#messages .message:last-child .body')?.textContent.startsWith('<img')");
            assertEquals("0", p.eval("String(document.querySelectorAll('#messages img').length)"));
            assertEquals("undefined", p.eval("String(document.body.dataset.owned)"));
        }
    }

    @Test
    void aReloadComesBackWhereItWas() throws Exception {
        Chat second = WebSteps.inboxChats(svc).get(1);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(second.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(second.title()));
            p.type("#text", "hola");
            settled(p);
            p.open(URI.create(core.address() + "?check")); // a reload: the code is gone from the address
            p.waitFor("document.getElementById('chat-title')?.textContent === " + quoted(second.title()));
            p.waitFor("document.getElementById('text')?.value === 'hola'");
        }
    }

    /**
     * A tab duplicated copies the first's session storage: it must not take the first's window (its place, its events)
     * nor the code the first's next reload needs. The duplicate gets in by a new page instead (Unichat opened again).
     */
    @Test
    void aDuplicatedTabTakesNothingOfTheFirst() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start();
             WebPage one = chrome.page(); WebPage two = chrome.newPage()) {
            ready(one, core);
            settled(one);
            String stored = one.eval("JSON.stringify(Object.assign({}, sessionStorage))");
            two.open(URI.create(core.address() + "style.css")); // the same site, without the page: its storage is set first
            var _ = two.eval("Object.entries(" + stored + ").forEach(([k, v]) => sessionStorage.setItem(k, v))");
            try {
                two.open(URI.create(core.address() + "?check"));
                two.waitFor(WebSteps.LISTED);
            } catch (java.io.IOException refused) {
                // no code of its own: it shows why, and the first is untouched
            }
            one.open(URI.create(core.address() + "?check")); // the first's reload
            one.waitFor(WebSteps.LISTED);
        }
    }

    @Test
    void twoTabsKeepTheirOwnPlace() throws Exception {
        Chat first = WebSteps.inboxChats(svc).getFirst();
        Chat second = WebSteps.inboxChats(svc).get(1);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start();
             WebPage one = chrome.page(); WebPage two = chrome.newPage()) {
            ready(one, core);
            ready(two, core);
            one.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(first.id()) + "]");
            one.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            two.click(WebSteps.CHAT_ROW + "[data-id=" + quoted(second.id()) + "]");
            two.waitFor("document.getElementById('chat-title').textContent === " + quoted(second.title()));
            settled(one);
            assertEquals(first.title(), one.text("#chat-title"), "the other tab's move is its own");
        }
    }

    @Test
    void theWebWindowSignsInSignsOutAndInAgain() throws Exception {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(page(core));
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, WebSteps.LISTED);
            p.click("#sign-out");
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, WebSteps.LISTED);
        }
    }

    @Test
    void itSpeaksThePersonsLanguage() throws Exception {
        I18n.use("es");
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            assertEquals("es", p.eval("document.documentElement.lang"));
            p.waitFor("document.title === " + quoted(app.unichat.service.WindowSignals.title(app.unichat.service.UnreadCount.of(svc.chats())))); // the core's, in its language
            assertEquals(I18n.t("rail.inbox"), p.text(".rail [data-id=\"rail:inbox\"] .label"), "the rail as the core names it");
            p.click(WebSteps.CHAT_ROW);
            p.waitFor("document.getElementById('send') !== null");
            assertEquals("Enviar", p.text("#send"));
        }
    }

    @Test
    void itIsUsableByKeyboardAlone() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(WebSteps.CHAT_ROW);
            p.waitFor("document.getElementById('send') !== null");
            var _ = p.eval("document.activeElement.blur()");
            Set<String> reached = new HashSet<>();
            for (int i = 0; i < 80 && !reached.containsAll(List.of("rail", "chats", "text", "send")); i++) {
                p.key("Tab");
                JsonNode at = HeadlessChrome.JSON.readTree(text(p.eval("""
                        (() => { const e = document.activeElement;
                          const name = (e.labels && e.labels.length ? e.labels[0].textContent : '') || e.getAttribute('aria-label') || e.textContent || '';
                          return JSON.stringify({zone: e.closest('.rail') ? 'rail' : e.closest('.chats') ? 'chats' : e.id, name: name.trim()}); })()""")));
                String zone = at.path("zone").asText();
                if (!zone.isEmpty()) assertFalse(at.path("name").asText().isEmpty(), "a name for " + zone);
                reached.add(zone);
            }
            assertTrue(reached.containsAll(List.of("rail", "chats", "text", "send")), reached.toString());
        }
    }

    private static String text(@Nullable String s) {
        return app.unichat.Present.of(s);
    }

    /**
     * A place the core tells while the window still asks where it is wins: the answer, older, drew the place before it
     * over the one told (a settings sheet the test opened at once never showed).
     */
    @Test
    void aPlaceToldWhileTheFirstIsAskedIsTheOneShown() throws Exception {
        Chat first = svc.chats().stream().filter(c -> !c.archived() && !c.space() && !c.bridgeBot()).findFirst().orElseThrow();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            // The first "where is this window" held on its way back until the test lets it go.
            p.beforeEachLoad("const sent = window.fetch; window.fetch = async (url, o) => { const r = await sent(url, o);"
                    + " if (url === 'rpc' && !window.placeHeld && JSON.parse(o.body).method === 'place' && JSON.parse(o.body).role === 'window') {"
                    + " window.placeHeld = true; await new Promise(go => { window.letPlaceGo = go; }); } return r; };");
            p.open(page(core));
            p.waitFor("window.letPlaceGo !== undefined");
            WindowStates.shared().of(WebSettingsSteps.windowId(p)).open(first.id());
            p.waitFor("document.querySelectorAll('#messages .message').length > 0");
            var _ = p.eval("window.letPlaceGo(); 0");
            settled(p);
            assertTrue(Boolean.parseBoolean(p.eval("document.querySelectorAll('#messages .message').length > 0")), "the chat told stays open");
        }
    }

    /**
     * Changes of the list told in a row (each move of the window tells at once) have the page ask for the list and the
     * rail one call at a time, and once more after, never once each.
     */
    @Test
    void listChangesInARowAskForTheListOneAtATime() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED + "window.rails = watch('chatList', 'rail');");
            ready(p, core);
            settled(p);
            int heard = heardList(p);
            int asked = app.unichat.Present.of(app.unichat.support.Numbers.intOf(app.unichat.Present.of(p.eval("String(window.lists.asked)"))));
            var _ = p.eval("Object.assign(window.lists, {holding: true, most: 0}) && Object.assign(window.rails, {most: 0}) && 0");
            WindowState w = WindowStates.shared().of(windowId(p));
            for (String typed : List.of("a", "ab", "abc")) w.search(typed);
            p.waitFor("window.heard.chatList >= " + (heard + 3)); // at least: news still on its way when counted comes too
            assertEquals("1", p.eval("String(window.lists.most)"), "one list on its way, however many changes");
            assertEquals("1", p.eval("String(window.rails.most)"), "and one rail");
            var _ = p.eval("window.lists.release()");
            settled(p);
            assertEquals(String.valueOf(asked + 2), p.eval("String(window.lists.asked)"), "the one on its way, then once more");
            w.search("");
        }
    }

    /** The chat open is asked for alone, never every chat of the session (megabytes), and follows its changes. */
    @Test
    void theChatOpenIsAskedForAloneAndFollowsItsChanges() throws Exception {
        app.unichat.service.ListedService listed = new app.unichat.service.ListedService();
        Chat ana = app.unichat.service.ListedService.chat("!ana", app.unichat.model.Network.TELEGRAM, "Ana", java.time.Instant.now());
        Chat luis = app.unichat.service.ListedService.chat("!luis", app.unichat.model.Network.TELEGRAM, "Luis", java.time.Instant.now());
        listed.put(ana, luis);
        try (CoreAlone core = CoreAlone.start(listed); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WATCHED);
            ready(p, core);
            p.click(".rows .row[data-id=\"!ana\"]");
            p.waitFor("document.getElementById('chat-title').textContent === 'Ana'");
            var _ = listed.sendText("!ana", "hola", null);
            p.waitFor("[...document.querySelectorAll('#messages .message .body')].some(b => b.textContent === 'hola')");
            ana.setTitle("Ana María");
            listed.put(ana);
            p.waitFor("document.getElementById('chat-title').textContent === 'Ana María'");
            p.click(".rows .row[data-id=\"!luis\"]");
            p.waitFor("document.getElementById('chat-title').textContent === 'Luis'");
            settled(p);
            assertEquals("0", p.eval("String(window.everyChat.asked)"), "never every chat of the session");
            listed.stop();
        }
    }

    /** The open chat's title and messages are one element of their own, with or without a chat open. */
    @Test
    void theChatIsOneElementOfItsOwn() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            assertEquals("true", p.eval("String(document.querySelector('#chat-title').parentElement.matches('.chat-view'))"), "no chat open");
            p.click(WebSteps.CHAT_ROW);
            p.waitFor("document.querySelector('#messages') !== null");
            assertEquals("true", p.eval("String(document.querySelector('#messages').parentElement.matches('.chat-view'))"), "a chat open");
        }
    }

    /**
     * A list asked as the session signs out reaches a core whose roles went ("No role chatList"): the page lets it go,
     * says nothing and signs in again as ever (it once failed the page, in a full run, now and then).
     */
    @Test
    void aListAskedAsTheSessionGoesIsLetGo() throws Exception {
        askedAsTheSessionGoes("view");
    }

    /** The list's own menu, asked after its list came as the session signs out, is let go the same way. */
    @Test
    void theListsMenuAskedAsTheSessionGoesIsLetGo() throws Exception {
        askedAsTheSessionGoes("menu");
    }

    /** {@code chatList.<method>} held before it goes while the place moves, the session signed out, then let go. */
    private static void askedAsTheSessionGoes(String method) throws java.io.IOException, InterruptedException {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.beforeEachLoad(WebSteps.WATCH + "window.held = watch('chatList', " + quoted(method) + ");");
            p.open(page(core));
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, WebSteps.LISTED);
            settled(p);
            var _ = p.eval("window.held.holdingAsked = true; 0");
            p.click(".rail [data-id=\"view:FOLDERS\"]"); // the place moves: the list is asked again, held before it goes
            p.waitFor("window.held.held.length > 0");
            p.click("#sign-out");
            until(p, "document.getElementById('demo') !== null");
            var _ = p.eval("window.held.holdingAsked = false; window.held.release(); 0");
            p.waitFor("window.held.now === 0");
            settled(p);
            assertEquals("true", p.eval("String(document.getElementById('error') === null)"), "the welcome says nothing of it");
            p.click("#demo");
            until(p, "document.getElementById('sign-out') !== null"); // signed in again, where it was (the folders)
            settled(p);
            assertEquals("[]", p.eval("JSON.stringify(window.reported.filter(m => m.includes('No role')))"), "nothing said of a session gone");
            assertEquals("true", p.eval("String(document.getElementById('error') === null)"), "nor shown");
        }
    }
}
