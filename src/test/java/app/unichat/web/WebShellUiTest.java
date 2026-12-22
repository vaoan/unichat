package app.unichat.web;

import app.unichat.CoreAlone;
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
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    /** The page's address with a fresh code, answers checked against the contract. */
    private static URI page(CoreAlone core) {
        return URI.create(core.address() + "?check#" + core.oneTimeCode());
    }

    /** The page opened and drawn, its chats listed. */
    private static void ready(WebPage p, CoreAlone core) throws java.io.IOException, InterruptedException {
        p.open(page(core));
        p.waitFor("document.querySelectorAll('.chats .chat').length > 0");
    }

    /** Waits until the page has no call on its way to the core. */
    private static void settled(WebPage p) throws java.io.IOException, InterruptedException {
        p.waitFor("document.documentElement.dataset.calls === '0'");
    }

    private static String quoted(String text) { return WebPage.quote(text); }

    /** Waits for {@code condition}, or ends with the error the page shows (a sign-in refused, a call failed). */
    private static void until(WebPage p, String condition) throws java.io.IOException, InterruptedException {
        p.waitFor("(() => { const e = document.getElementById('error'); if (e) throw new Error('the page says: ' + e.textContent); return "
                + condition + "; })()");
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

    /** The page's title carries the unread count as the core says it, and follows it. */
    @Test
    void theTitleCarriesTheCoresCount() throws Exception {
        app.unichat.service.ScriptedChatService scripted = new app.unichat.service.ScriptedChatService();
        Chat read = scripted.chats().stream().filter(c -> !c.archived() && !c.muted() && !c.space() && !c.bridgeBot()
                && !c.lowPriority() && !c.isUnread()).findFirst().orElseThrow();
        int unread = app.unichat.service.UnreadCount.of(scripted.chats());
        try (CoreAlone core = CoreAlone.start(scripted); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.title === " + quoted(WindowStates.title(unread)));
            scripted.receive(read.id(), "hola");
            p.waitFor("document.title === " + quoted(WindowStates.title(unread + 1)));
        }
    }

    @Test
    void itListsTheCoresChats() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.waitFor("document.querySelectorAll('.chats .chat').length === " + svc.chats().size());
            assertEquals(svc.chats().getFirst().title(), p.text(".chats .chat .title"));
        }
    }

    @Test
    void aChatOpensAndWhatsSentReachesTheCoreAndComesBack() throws Exception {
        Chat first = svc.chats().getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat[data-id=" + quoted(first.id()) + "]");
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
        Chat first = refusing.chats().getFirst();
        try (CoreAlone core = CoreAlone.start(refusing); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            p.type("#text", "hola");
            p.key("Enter");
            p.waitFor("document.getElementById('error') !== null");
            settled(p);
            assertEquals("hola", p.eval("document.getElementById('text').value"), "the box keeps it");
            assertEquals("hola", WindowStates.shared().of("test").draft(first.id()), "and so does the draft");
        }
    }

    /** What is typed reaches the core in the order typed, however its answers come back: the last keystroke wins. */
    @Test
    void draftsReachTheCoreInTheOrderTyped() throws Exception {
        Chat first = svc.chats().getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat[data-id=" + quoted(first.id()) + "]");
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
        Chat first = svc.chats().getFirst();
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat[data-id=" + quoted(first.id()) + "]");
            p.waitFor("document.querySelectorAll('#messages .message').length > 0");
            var _ = svc.sendText(first.id(), "<img src=x onerror=\"document.body.dataset.owned='yes'\">", null);
            p.waitFor("document.querySelector('#messages .message:last-child .body')?.textContent.startsWith('<img')");
            assertEquals("0", p.eval("String(document.querySelectorAll('#messages img').length)"));
            assertEquals("undefined", p.eval("String(document.body.dataset.owned)"));
        }
    }

    @Test
    void aReloadComesBackWhereItWas() throws Exception {
        Chat second = svc.chats().get(1);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat[data-id=" + quoted(second.id()) + "]");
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
                two.waitFor("document.querySelectorAll('.chats .chat').length > 0");
            } catch (java.io.IOException refused) {
                // no code of its own: it shows why, and the first is untouched
            }
            one.open(URI.create(core.address() + "?check")); // the first's reload
            one.waitFor("document.querySelectorAll('.chats .chat').length > 0");
        }
    }

    @Test
    void twoTabsKeepTheirOwnPlace() throws Exception {
        Chat first = svc.chats().getFirst();
        Chat second = svc.chats().get(1);
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start();
             WebPage one = chrome.page(); WebPage two = chrome.newPage()) {
            ready(one, core);
            ready(two, core);
            one.click(".chats .chat[data-id=" + quoted(first.id()) + "]");
            one.waitFor("document.getElementById('chat-title').textContent === " + quoted(first.title()));
            two.click(".chats .chat[data-id=" + quoted(second.id()) + "]");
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
            until(p, "document.querySelectorAll('.chats .chat').length > 0");
            p.click("#sign-out");
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, "document.querySelectorAll('.chats .chat').length > 0");
        }
    }

    @Test
    void itSpeaksThePersonsLanguage() throws Exception {
        I18n.use("es");
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            assertEquals("es", p.eval("document.documentElement.lang"));
            p.waitFor("document.title === " + quoted(WindowStates.title(app.unichat.service.UnreadCount.of(svc.chats())))); // the core's, in its language
            assertEquals(I18n.t("chatList.title.unread"), p.text(".rail [data-view=UNREAD]"), "the lists as the core names them");
            p.click(".chats .chat");
            p.waitFor("document.getElementById('send') !== null");
            assertEquals("Enviar", p.text("#send"));
        }
    }

    @Test
    void itIsUsableByKeyboardAlone() throws Exception {
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click(".chats .chat");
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
}
