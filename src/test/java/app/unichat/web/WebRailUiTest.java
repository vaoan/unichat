package app.unichat.web;

import app.unichat.CoreAlone;
import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.api.ChatList.RailButton;
import app.unichat.api.CloudSync;
import app.unichat.api.MenuItem;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.FakeCloud;
import app.unichat.service.FakeSession;
import app.unichat.service.ListedService;
import app.unichat.service.OlderChats;
import app.unichat.service.OlderService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.settings.Settings;
import app.unichat.support.Formats;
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

/** The web window draws the rail as the core does ({@code chatList.rail}), and tells the core each button and menu item chosen. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebRailUiTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final String HOSTILE = "<img src=x onerror=\"window.bad=1\">";

    private final OlderService svc = new OlderService();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, WindowStates.shared(), later, Clock.fixed(NOW, ZoneOffset.UTC));

    @AfterEach
    void clean() {
        WindowViews.forget(svc);
        WindowStates.shared().flush();
        Settings.get().clearSession();
        svc.stop();
    }

    private static Account account(String id, Network n, String label, AccountStatus status) {
        return new Account(id, n, label, status, null);
    }

    private static Chat unread(String id, Network n, int count) {
        Chat c = ListedService.chat(id, n, id.substring(1), NOW.minusSeconds(60));
        c.setUnreadCount(count);
        return c;
    }

    private ChatList list(WebPage p) throws IOException, InterruptedException {
        return views.list(windowId(p));
    }

    private static WindowState place(WebPage p) throws IOException, InterruptedException {
        return WindowStates.shared().of(windowId(p));
    }

    private static String button(String id) {
        return ".rail [data-id=" + quoted(id) + "]";
    }

    /** A rail button as the page draws it: its text, its name for a screen reader, its badge, mark and whether it's where the window is. */
    private static JsonNode drawn(WebPage p, String id) throws IOException, InterruptedException {
        return HeadlessChrome.JSON.readTree(Present.of(p.eval("(() => { const e = document.querySelector(" + quoted(button(id)) + ");"
                + " return JSON.stringify({label: e.querySelector('.label').textContent, a11y: e.getAttribute('aria-label'),"
                + " badge: e.querySelector('.badge')?.textContent ?? '', mark: e.dataset.mark,"
                + " current: e.getAttribute('aria-current') === 'page', ring: !!e.querySelector('.ring')}); })()")));
    }

    /** Waits until the page draws rail button {@code b} as the core says it. */
    private static void drawnAsTheCore(WebPage p, RailButton b) throws IOException, InterruptedException {
        String e = "document.querySelector(" + quoted(button(b.id())) + ")";
        until(p, e + "?.getAttribute('aria-label') === " + quoted(b.a11y()) + " && (" + e + ".getAttribute('aria-current') === 'page') === "
                + b.active());
        JsonNode d = drawn(p, b.id());
        assertEquals(b.label(), d.path("label").asText(), b.id());
        assertEquals(b.badge(), d.path("badge").asText(), b.id());
        assertEquals(b.mark().name(), d.path("mark").asText(), b.id());
        assertEquals(b.ring() >= 0, d.path("ring").asBoolean(), b.id());
    }

    /** The core's list moved on: its pause run once the page asked for it. */
    private void told(WebPage p) throws IOException, InterruptedException {
        settled(p);
        later.runAll();
        settled(p);
    }

    @Test
    void theRailsPlacesShowTheirLists() throws Exception {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.put(unread("!ana", Network.TELEGRAM, 0));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            ChatList.RailView rail = list(p).rail();
            for (RailButton b : rail.places()) drawnAsTheCore(p, b);
            for (RailButton b : rail.below()) drawnAsTheCore(p, b);
            drawnAsTheCore(p, rail.addAccount());
            drawnAsTheCore(p, rail.settings());
            assertEquals(List.of(ChatList.RAIL_INBOX, "view:FOLDERS", "network:TELEGRAM", "view:ARCHIVED", "addAccount", "settings"),
                    HeadlessChrome.JSON.readValue(Present.of(
                    p.eval("JSON.stringify([...document.querySelectorAll('.rail .rail-button')].map(b => b.dataset.id))")), List.class),
                    "the places, the networks, the archive below them, then the tools: the core's order");

            p.click(button("view:ARCHIVED"));
            until(p, "document.querySelector(" + quoted(button("view:ARCHIVED")) + ").getAttribute('aria-current') === 'page'");
            assertEquals(View.ARCHIVED, place(p).place().view());
            p.click(button("view:FOLDERS"));
            until(p, "document.querySelector(" + quoted(button("view:FOLDERS")) + ").getAttribute('aria-current') === 'page'");
            assertEquals(View.FOLDERS, place(p).place().view());
            p.click(button(ChatList.RAIL_INBOX));
            until(p, "document.querySelector(" + quoted(button(ChatList.RAIL_INBOX)) + ").getAttribute('aria-current') === 'page'");
            assertEquals(View.INBOX, place(p).place().view());

            p.click(button("addAccount"));
            until(p, "document.querySelector('#settings')?.dataset.page === 'accounts'");
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "accounts"), place(p).place().sheet());
        }
    }

    @Test
    void theInboxBadgeCountsUnreadChats() throws Exception {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.put(unread("!ana", Network.TELEGRAM, 2), unread("!beto", Network.TELEGRAM, 1));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            RailButton inbox = list(p).rail().places().getFirst();
            assertEquals(2, inbox.unread());
            drawnAsTheCore(p, inbox);
            assertEquals(Formats.badge(2), drawn(p, ChatList.RAIL_INBOX).path("badge").asText());

            svc.put(unread("!caro", Network.TELEGRAM, 5)); // a message received
            told(p);
            until(p, "document.querySelector(" + quoted(button(ChatList.RAIL_INBOX) + " .badge") + ")?.textContent === "
                    + quoted(Formats.badge(3)));
            drawnAsTheCore(p, list(p).rail().places().getFirst());
        }
    }

    @Test
    void eachNetworkInUseHasItsButtonMarkAndCount() throws Exception {
        svc.setAccounts(account("tg1", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED),
                account("tg2", Network.TELEGRAM, "Trabajo", AccountStatus.CONNECTING),
                account("wa", Network.WHATSAPP, "WhatsApp", AccountStatus.NEEDS_LOGIN),
                account("sg", Network.SIGNAL, "Signal", AccountStatus.NEEDS_LOGIN));
        svc.put(unread("!ana", Network.TELEGRAM, 3), unread("!wa", Network.WHATSAPP, 1));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            List<RailButton> networks = list(p).rail().networks();
            assertEquals(List.of(Network.WHATSAPP, Network.TELEGRAM), networks.stream().map(RailButton::network).toList(),
                    "the networks in use: Signal, signed out with no chats, isn't");
            until(p, "JSON.stringify([...document.querySelectorAll('.rail .networks .rail-button')].map(b => b.dataset.id)) === "
                    + quoted(HeadlessChrome.JSON.writeValueAsString(networks.stream().map(RailButton::id).toList())));
            for (RailButton b : networks) drawnAsTheCore(p, b);
            assertEquals("BROKEN", drawn(p, "network:WHATSAPP").path("mark").asText());
            assertEquals("RECOVERING", drawn(p, "network:TELEGRAM").path("mark").asText());

            p.click(button("network:TELEGRAM"));
            until(p, "document.querySelector(" + quoted(button("network:TELEGRAM")) + ").getAttribute('aria-current') === 'page'");
            assertEquals(Network.TELEGRAM, place(p).place().network());
            assertEquals("Telegram", p.text("#list-title"), "the list follows");
        }
    }

    @Test
    void aNetworksMenuOffersItsAccountsOlderChatsAndAnother() throws Exception {
        svc.setAccounts(account("tg1", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED),
                account("tg2", Network.TELEGRAM, HOSTILE, AccountStatus.CONNECTED));
        svc.plans(new OlderChats.Plan(Network.TELEGRAM, 100, true, false, false, null));
        svc.put(unread("!ana", Network.TELEGRAM, 0));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            String tg = "network:TELEGRAM";
            List<MenuItem> items = list(p).menu(tg);
            String ids = HeadlessChrome.JSON.writeValueAsString(items.stream().map(MenuItem::id).toList());
            String labels = HeadlessChrome.JSON.writeValueAsString(items.stream().map(MenuItem::label).toList());
            String shown = "JSON.stringify([...document.querySelectorAll('#menu .menu-item')].map(i => i.dataset.id))";
            String shownLabels = "JSON.stringify([...document.querySelectorAll('#menu .menu-item .label')].map(i => i.textContent))";

            p.rightClick(button(tg));
            until(p, shown + " === " + quoted(ids));
            assertEquals(labels, p.eval(shownLabels), "the core's items and words, a stranger's name as text");
            assertEquals("undefined", p.eval("String(window.bad)"));
            p.key("Escape");
            until(p, "document.getElementById('menu') === null && document.activeElement === document.querySelector(" + quoted(button(tg)) + ")");

            p.key("ContextMenu"); // the menu key on the button
            until(p, shown + " === " + quoted(ids));
            p.click("#menu .menu-item[data-id=older]");
            until(p, "document.querySelector('#sheet[data-kind=OLDER_CHATS]') !== null");
            settled(p);
            assertEquals(new Sheet(Sheet.Kind.OLDER_CHATS, Network.TELEGRAM, ""), place(p).place().sheet(), "the sheet for that network");
            p.key("Escape");
            until(p, "document.getElementById('sheet') === null");

            p.rightClick(button(tg));
            until(p, shown + " === " + quoted(ids));
            p.click("#menu .menu-item[data-id=" + quoted("account:tg2") + "]");
            until(p, "document.getElementById('menu') === null");
            settled(p);
            assertEquals("tg2", place(p).place().accountId(), "an account of it chosen");
        }
    }

    @Test
    void theGearOpensSettingsOnCloudWhileFilesGoUp() throws Exception {
        FakeCloud cloud = new FakeCloud();
        svc.put(unread("!ana", Network.TELEGRAM, 0));
        try (CoreAlone core = CoreAlone.start(svc); HeadlessChrome chrome = HeadlessChrome.start(); WebPage p = chrome.page()) {
            ready(p, core);
            views.useSession(new FakeSession(cloud)); // after the core's own (the demo's has no cloud)
            told(p);
            drawnAsTheCore(p, list(p).rail().settings());
            p.click(button("settings"));
            String first = views.settings(windowId(p)).nav().getFirst().id();
            until(p, "document.querySelector('#settings')?.dataset.page === " + quoted(first));
            place(p).closeSheet();
            until(p, "document.querySelector('#settings') === null");

            cloud.status(new CloudSync.Status(true, NOW, null, 0, 9,
                    new CloudSync.Activity(CloudSync.Step.UPLOADING, 2, 12, "foto.jpg", 450, 1000, 2_400_000), 0, null, 0, null));
            told(p);
            until(p, "document.querySelector(" + quoted(button("settings") + " .ring") + ") !== null");
            RailButton gear = list(p).rail().settings();
            assertTrue(gear.ring() > 0, "the round so far");
            drawnAsTheCore(p, gear);
            assertEquals(String.valueOf(gear.ring()), p.eval("document.querySelector(" + quoted(button("settings") + " .ring")
                    + ").style.getPropertyValue('--ring')"), "drawn as far as the core says");
            p.click(button("settings"));
            until(p, "document.querySelector('#settings')?.dataset.page === 'cloud'");
            assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "cloud"), place(p).place().sheet());
        }
    }
}
