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
            assertEquals(I18n.t("web.title"), p.eval("document.title"));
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
