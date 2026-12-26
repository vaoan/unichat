package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.api.NewChat;
import app.unichat.api.WindowState;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Contact;
import app.unichat.model.Network;
import app.unichat.service.ContactsService;
import app.unichat.service.ListedService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static app.unichat.web.WebSteps.quoted;
import static app.unichat.web.WebSteps.ready;
import static app.unichat.web.WebSteps.settled;
import static app.unichat.web.WebSteps.until;
import static app.unichat.web.WebSteps.windowId;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The web window draws new chat as the core runs it ({@code newChat}), and tells the core each choice, text and pick. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebNewChatUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final String HOSTILE = "<img src=x onerror=\"window.bad=1\">";

    private final ContactsService svc = new ContactsService();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private static Account account(String id, Network n, String label) {
        return new Account(id, n, label, AccountStatus.CONNECTED, null);
    }

    private NewChat newChat(WebPage p) throws IOException, InterruptedException {
        return views.newChat(windowId(p));
    }

    private WindowState.Place place(WebPage p) throws IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p)).place();
    }

    /** The list's new chat pressed, and the sheet drawn with the core's networks. */
    private void openSheet(WebPage p) throws IOException, InterruptedException {
        p.click("#new-chat");
        p.waitFor("document.querySelector('#sheet[data-kind=NEW_CHAT] #new-chat-search') !== null");
        String ids = HeadlessChrome.JSON.writeValueAsString(newChat(p).view().networks().stream().map(ChatList.Choice::id).toList());
        until(p, "JSON.stringify([...document.querySelectorAll('.new-chat .networks .choice')].map(c => c.dataset.id)) === " + quoted(ids));
    }

    /** Waits until the contacts drawn are the core's rows, by name, in its order. */
    private void rowsAreTheCores(WebPage p) throws IOException, InterruptedException {
        List<String> names = newChat(p).view().rows().stream().map(NewChat.ContactRow::name).toList();
        until(p, "JSON.stringify([...document.querySelectorAll('.new-chat .contact .name')].map(n => n.textContent)) === "
                + quoted(HeadlessChrome.JSON.writeValueAsString(names)));
    }

    /** The search box is named as the core names it, and what the core says is in a status region. */
    private void saidAsTheCoreSays(WebPage p) throws IOException, InterruptedException {
        NewChat.NewChatView v = newChat(p).view();
        String status = v.status() == null ? "" : v.status();
        until(p, "document.getElementById('new-chat-status').textContent === " + quoted(status));
        assertEquals(v.searchA11y(), p.eval("document.getElementById('new-chat-search').getAttribute('aria-label')"));
        assertEquals("status", p.eval("document.getElementById('new-chat-status').getAttribute('role')"));
    }

    private static String choice(String kind, String id) {
        return ".new-chat ." + kind + " .choice[data-id=" + quoted(id) + "]";
    }

    @Test
    void aNetworkAndAccountAreChosenThenAContact() throws Exception {
        svc.setAccounts(account("wa1", Network.WHATSAPP, "Personal"), account("wa2", Network.WHATSAPP, "Trabajo"),
                account("tg", Network.TELEGRAM, "Telegram"));
        svc.put(ListedService.chat("!ana", Network.WHATSAPP, "Ana Restrepo", NOW));
        svc.contactsOf(Network.WHATSAPP, new Contact("ana", "Ana Restrepo", List.of("tel:+573001112233"), null, "!ana"),
                new Contact("beto", "Beto", List.of(), null, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            openSheet(p);
            assertEquals("true", p.eval("document.activeElement.id === 'new-chat-search' ? 'true' : document.activeElement.id"),
                    "the keyboard starts in the search");
            for (ChatList.Choice c : newChat(p).view().networks()) {
                JsonNode drawn = HeadlessChrome.JSON.readTree(Present.of(p.eval("(() => { const e = document.querySelector("
                        + quoted(choice("networks", c.id())) + "); return JSON.stringify({label: e.textContent, a11y: e.getAttribute('aria-label'),"
                        + " on: e.getAttribute('aria-pressed')}); })()")));
                assertEquals(c.label(), drawn.path("label").asText());
                assertEquals(c.a11y(), drawn.path("a11y").asText());
                assertEquals(String.valueOf(c.on()), drawn.path("on").asText());
            }
            List<ChatList.Choice> accounts = newChat(p).view().accounts();
            assertEquals(2, accounts.size(), "WhatsApp's two accounts");
            until(p, "document.querySelectorAll('.new-chat .accounts .choice').length === 2");
            p.click(choice("accounts", "account:wa2"));
            until(p, "document.querySelector(" + quoted(choice("accounts", "account:wa2")) + ").getAttribute('aria-pressed') === 'true'");
            assertEquals("contacts wa2", svc.calls().getLast());
            rowsAreTheCores(p);
            saidAsTheCoreSays(p);

            p.click(choice("networks", "network:TELEGRAM"));
            until(p, "document.querySelector('.new-chat .accounts') === null");
            saidAsTheCoreSays(p);
            assertEquals(I18n.t("newChat.typeToSearch", "Telegram"), newChat(p).view().status(), "no contacts: it says to type");

            p.click(choice("networks", "network:WHATSAPP"));
            until(p, "document.querySelector('.new-chat .contact[data-id=\"contact:ana\"]') !== null");
            p.click(".new-chat .contact[data-id=\"contact:ana\"]");
            until(p, "document.getElementById('sheet') === null");
            settled(p);
            assertEquals("!ana", place(p).chatId(), "its chat opens");
            assertEquals(WindowState.Sheet.NONE, place(p).sheet());
        }
    }

    @Test
    void localMatchesShowAtOnceAndTheBridgesFollow() throws Exception {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal"));
        svc.put(ListedService.chat("!x", Network.WHATSAPP, "X", NOW));
        svc.contactsOf(Network.WHATSAPP, new Contact("ana", "Ana Restrepo", List.of(), null, null),
                new Contact("beto", "Beto", List.of(), null, null), new Contact("anabel", "Anabel", List.of(), null, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            openSheet(p);
            p.type("#new-chat-search", "an");
            until(p, "document.querySelectorAll('.new-chat .contact').length === 2");
            settled(p);
            rowsAreTheCores(p);
            assertEquals(List.of("Ana Restrepo", "Anabel"), newChat(p).view().rows().stream().map(NewChat.ContactRow::name).toList());
            assertEquals(List.of(), svc.searches(), "the bridge waits for the pause");
            saidAsTheCoreSays(p);
            assertEquals(I18n.t("newChat.searching"), newChat(p).view().status());

            later.runDue(300);
            assertEquals(List.of("an"), svc.searches().stream().map(ContactsService.Search::query).toList());
            svc.searches().getFirst().answer().complete(List.of(new Contact("anabel", "Anabel", List.of(), null, null),
                    new Contact("x", HOSTILE, List.of("@" + "an".repeat(3)), null, null)));
            until(p, "document.querySelectorAll('.new-chat .contact').length === 3");
            rowsAreTheCores(p);
            saidAsTheCoreSays(p);
            assertEquals(HOSTILE, p.text(".new-chat .contact[data-id=\"contact:x\"] .name"), "a stranger's name is text");
            assertEquals("0", p.eval("String(document.querySelectorAll('.new-chat img').length)"));
            assertEquals("undefined", p.eval("typeof window.bad"));
        }
    }

    @Test
    void aTypedNumberIsLookedUpAndOpened() throws Exception {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram"));
        svc.put(ListedService.chat("!x", Network.TELEGRAM, "X", NOW));
        svc.resolves("+34600112233", new Contact("c34", "+34 600 11 22 33", List.of(), null, null));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            openSheet(p);
            p.type("#new-chat-search", "+34 600 11 22 33");
            until(p, "document.querySelector('.new-chat .contact')?.dataset.id === " + quoted(NewChat.TYPED));
            assertEquals(I18n.t("newChat.writeTo", "+34 600 11 22 33"), p.text(".new-chat .contact .name"));
            saidAsTheCoreSays(p);
            p.key("Enter");
            until(p, "document.getElementById('new-chat-status').textContent === " + quoted(I18n.t("newChat.creating")));
            assertTrue(svc.calls().containsAll(List.of("resolve +34600112233", "openDm c34")), svc.calls().toString());
            saidAsTheCoreSays(p);
            svc.put(ListedService.chat("!dm-c34", Network.TELEGRAM, "+34 600 11 22 33", NOW));
            until(p, "document.getElementById('sheet') === null");
            settled(p);
            assertEquals("!dm-c34", place(p).chatId(), "the room the bridge made opens");
            assertEquals(WindowState.Sheet.NONE, place(p).sheet());
        }
    }

    /** Signing out withdraws new chat's role and what heard it: signed in again, the sheet still hears the core. */
    @Test
    void theSheetStillHearsTheCoreAfterSigningOutAndInAgain() throws Exception {
        try (CoreAlone core = CoreAlone.start(null); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            p.open(WebSteps.page(core));
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, WebSteps.LISTED);
            p.click("#new-chat");
            until(p, "document.querySelector('.new-chat .networks .choice') !== null");
            p.key("Escape");
            until(p, "document.getElementById('sheet') === null");
            p.click("#sign-out");
            until(p, "document.getElementById('demo') !== null");
            p.click("#demo");
            until(p, WebSteps.LISTED);
            p.click("#new-chat");
            String other = ".new-chat .networks .choice[aria-pressed=false]";
            until(p, "document.querySelector(" + quoted(other) + ") !== null");
            String id = Present.of(p.eval("document.querySelector(" + quoted(other) + ").dataset.id"));
            p.click(other);
            until(p, "document.querySelector(" + quoted(choice("networks", id)) + ")?.getAttribute('aria-pressed') === 'true'");
        }
    }

    /** With nothing connected the search can't be typed in: the keyboard lands on what can be used, inside the sheet. */
    @Test
    void theKeyboardStartsOnAControlItCanUse() throws Exception {
        svc.setAccounts(new Account("wa", Network.WHATSAPP, "Personal", AccountStatus.NEEDS_LOGIN, null));
        svc.put(ListedService.chat("!x", Network.WHATSAPP, "X", NOW));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            p.click("#new-chat");
            until(p, "document.getElementById('new-chat-status')?.textContent === " + quoted(I18n.t("newChat.connectFirst")));
            until(p, "document.getElementById('new-chat-search').disabled");
            settled(p);
            assertEquals("true", p.eval("(() => { const a = document.activeElement; return String(a !== null && a.closest('#sheet') !== null"
                    + " && !a.disabled); })()"), "the keyboard is on a control of the sheet it can use");
        }
    }

    /** Tab and Shift+Tab go round the sheet's controls and never reach the page under it. */
    @Test
    void theKeyboardStaysInTheSheet() throws Exception {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal"), account("tg", Network.TELEGRAM, "Telegram"));
        svc.put(ListedService.chat("!x", Network.WHATSAPP, "X", NOW));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            openSheet(p);
            settled(p);
            String inside = "String(document.activeElement?.closest('#sheet') !== null)";
            int controls = Integer.parseInt(Present.of(p.eval("String(document.querySelectorAll('#sheet button:not(:disabled), #sheet input:not(:disabled)').length)")));
            for (int i = 0; i < controls + 2; i++) {
                p.key("Tab");
                assertEquals("true", p.eval(inside), "Tab " + (i + 1) + " stays in the sheet");
            }
            for (int i = 0; i < controls + 2; i++) {
                p.key("Tab", true);
                assertEquals("true", p.eval(inside), "Shift+Tab " + (i + 1) + " stays in the sheet");
            }
        }
    }
}
