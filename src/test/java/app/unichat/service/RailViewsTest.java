package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.RailButton;
import app.unichat.api.ChatList.RailView;
import app.unichat.api.CloudSync;
import app.unichat.api.LoadOlderChats;
import app.unichat.api.MenuItem;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.OlderChats.Plan;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The rail as the core draws it for one window ({@code chatList.rail}): its places, networks, counts, menus and gear. */
class RailViewsTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private final OlderService svc = new OlderService();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.fixed(NOW, ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final ChatList list = views.list("w");

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Account account(String id, Network n, AccountStatus status) {
        return new Account(id, n, id, status, null);
    }

    private static Chat unread(String id, Network n, int count) {
        Chat c = chat(id, n, id, NOW.minusSeconds(60));
        c.setUnreadCount(count);
        return c;
    }

    private List<Network> networks() {
        return list.rail().networks().stream().map(RailButton::network).toList();
    }

    private RailButton button(Network n) {
        return list.rail().networks().stream().filter(b -> b.network() == n).findFirst()
                .orElseThrow(() -> new AssertionError(n + " in " + list.rail()));
    }

    private RailButton place(String id) {
        ChatList.RailView r = list.rail();
        return java.util.stream.Stream.concat(r.places().stream(), r.below().stream()).filter(b -> b.id().equals(id)).findFirst()
                .orElseThrow(() -> new AssertionError(id + " in " + list.rail()));
    }

    @Test
    void onlyNetworksInUseShowAndAClosedSessionStaysMarked() {
        svc.setAccounts(account("tg", Network.TELEGRAM, AccountStatus.CONNECTED), account("wa", Network.WHATSAPP, AccountStatus.NEEDS_LOGIN),
                account("ig", Network.INSTAGRAM, AccountStatus.NEEDS_LOGIN));
        Chat bot = chat("!bot", Network.MATRIX, "bot", NOW);
        bot.setBridgeBot(true);
        svc.put(chat("!wa", Network.WHATSAPP, "Ana", NOW), bot);
        assertEquals(List.of(Network.WHATSAPP, Network.TELEGRAM), networks(),
                "a working account, or a closed session that still has its chats; no Signal, no Instagram without chats, no Matrix of bots");
        assertEquals(RailButton.Mark.BROKEN, button(Network.WHATSAPP).mark(), "a session closed stays in sight, marked");
        assertEquals(RailButton.Mark.NONE, button(Network.TELEGRAM).mark());
        assertEquals("network:WHATSAPP", button(Network.WHATSAPP).id());

        svc.put(chat("!m", Network.MATRIX, "Sala", NOW));
        assertEquals(List.of(Network.WHATSAPP, Network.TELEGRAM, Network.MATRIX), networks(), "Matrix with its own chats");
        assertEquals(List.of(ChatList.RAIL_INBOX, "view:FOLDERS"), list.rail().places().stream().map(RailButton::id).toList());
        assertEquals(List.of("view:ARCHIVED"), list.rail().below().stream().map(RailButton::id).toList(),
                "the archive below the networks, as the rail always had it");
        RailView r = list.rail();
        assertEquals(I18n.t("rail.inbox"), r.places().getFirst().label());
        assertEquals(I18n.t("rail.addAccounts"), r.addAccount().label());
        assertEquals("addAccount", r.addAccount().id());
        assertEquals("settings", r.settings().id());
    }

    @Test
    void theWorstAccountSpeaksForTheNetwork() {
        svc.setAccounts(account("a", Network.TELEGRAM, AccountStatus.CONNECTED), account("b", Network.TELEGRAM, AccountStatus.CONNECTING));
        RailButton tg = button(Network.TELEGRAM);
        assertEquals("Telegram" + I18n.n("rail.accounts", 2) + I18n.t("rail.status.connecting"), tg.label());
        assertEquals(RailButton.Mark.RECOVERING, tg.mark());

        svc.setAccounts(account("a", Network.TELEGRAM, AccountStatus.CONNECTING), account("b", Network.TELEGRAM, AccountStatus.ERROR));
        assertEquals("Telegram" + I18n.n("rail.accounts", 2) + I18n.t("rail.status.error"), button(Network.TELEGRAM).label(),
                "an error over connecting");

        svc.setAccounts(account("a", Network.TELEGRAM, AccountStatus.CONNECTED), account("b", Network.TELEGRAM, AccountStatus.ERROR),
                account("c", Network.TELEGRAM, AccountStatus.NEEDS_LOGIN));
        tg = button(Network.TELEGRAM);
        assertEquals("Telegram" + I18n.n("rail.accounts", 2) + I18n.t("rail.status.needsLogin"), tg.label(),
                "signed out over an error; the accounts that work are counted");
        assertEquals(RailButton.Mark.BROKEN, tg.mark());

        svc.setAccounts(account("a", Network.TELEGRAM, AccountStatus.CONNECTED));
        assertEquals("Telegram", button(Network.TELEGRAM).label(), "one working account: its name alone");
        assertEquals(tg.label(), tg.a11y(), "nothing unread: what's said is its label");
    }

    @Test
    void eachNetworkCountsItsUnreadAndTheInboxAll() {
        svc.setAccounts(account("tg", Network.TELEGRAM, AccountStatus.CONNECTED), account("wa", Network.WHATSAPP, AccountStatus.CONNECTED),
                account("sg", Network.SIGNAL, AccountStatus.CONNECTED));
        Chat muted = unread("!muted", Network.TELEGRAM, 4);
        muted.setMuted(true);
        Chat archived = unread("!old", Network.WHATSAPP, 2);
        archived.setArchived(true);
        svc.put(unread("!a", Network.TELEGRAM, 3), unread("!b", Network.TELEGRAM, 1), muted, unread("!c", Network.WHATSAPP, 1), archived,
                chat("!d", Network.SIGNAL, "d", NOW));
        for (Network n : List.of(Network.TELEGRAM, Network.WHATSAPP, Network.SIGNAL)) {
            long expected = svc.chats().stream().filter(c -> c.network() == n && UnreadCount.inboxUnread(c)).count();
            RailButton b = button(n);
            assertEquals(expected, b.unread(), n.name());
            assertEquals(expected == 0 ? "" : Formats.badge(expected), b.badge(), n.name());
            assertEquals(expected == 0 ? b.label() : b.label() + ", " + I18n.n("rail.unread", expected), b.a11y(), n.name());
        }
        assertEquals(2, button(Network.TELEGRAM).unread(), "a muted chat doesn't count");
        RailButton inbox = place(ChatList.RAIL_INBOX);
        assertEquals(UnreadCount.of(svc.chats()), inbox.unread(), "the inbox counts as every window's title does");
        assertEquals(3, inbox.unread());
        assertEquals(I18n.t("rail.inbox") + ", " + I18n.n("rail.unread", 3), inbox.a11y());
        assertEquals(Formats.badge(3), inbox.badge());
    }

    @Test
    void theActivePlaceIsMarked() {
        svc.setAccounts(account("tg", Network.TELEGRAM, AccountStatus.CONNECTED));
        assertTrue(place(ChatList.RAIL_INBOX).active());
        assertFalse(button(Network.TELEGRAM).active());

        place.showNetwork(Network.TELEGRAM, null);
        place.search("hola");
        list.choose("view:ARCHIVED");
        assertEquals(View.ARCHIVED, place.place().view());
        assertNull(place.place().network(), "the archive is every network's");
        assertEquals("", place.place().search(), "unsearched");
        assertTrue(place("view:ARCHIVED").active());
        assertFalse(place(ChatList.RAIL_INBOX).active());

        list.choose("view:FOLDERS");
        assertTrue(place("view:FOLDERS").active());
        assertFalse(place("view:ARCHIVED").active());
        assertFalse(place(ChatList.RAIL_INBOX).active());

        list.choose("network:TELEGRAM");
        assertEquals(Network.TELEGRAM, place.place().network());
        assertEquals(View.INBOX, place.place().view(), "the folders give way to the inbox");
        assertTrue(button(Network.TELEGRAM).active());
        assertFalse(place(ChatList.RAIL_INBOX).active());

        list.choose(ChatList.RAIL_INBOX);
        assertNull(place.place().network());
        assertTrue(place(ChatList.RAIL_INBOX).active());
        assertFalse(button(Network.TELEGRAM).active());

        list.choose("network:NOPE");
        assertNull(place.place().network(), "a network the core doesn't know changes nothing");
    }

    @Test
    void aNetworksMenuOffersItsAccountsOlderChatsAndAnother() throws Exception {
        svc.setAccounts(account("a", Network.TELEGRAM, AccountStatus.CONNECTED),
                new Account("b", Network.TELEGRAM, "Trabajo, con un nombre larguísimo que no cabe en ningún menú", AccountStatus.CONNECTED, null),
                account("wa", Network.WHATSAPP, AccountStatus.CONNECTED));
        svc.plans(new Plan(Network.TELEGRAM, 100, true, false, false, null));
        String tg = "network:TELEGRAM";
        List<MenuItem> menu = list.menu(tg);
        assertEquals(List.of("all", "account:a", "account:b", LoadOlderChats.OFFER, "addAnother"), menu.stream().map(MenuItem::id).toList());
        assertEquals(I18n.t("rail.allAccounts", "Telegram"), menu.getFirst().label());
        assertEquals("a", menu.get(1).label());
        assertEquals(ChatMenus.NAME_MAX + 1, menu.get(2).label().length(), "a long name is cut in a menu: " + menu.get(2).label());
        assertEquals(views.older("w").offer(Network.TELEGRAM), menu.get(3), "the older chats' item is LoadOlderChats'");
        assertEquals(I18n.t("rail.addAnother", "Telegram"), menu.get(4).label());
        assertTrue(menu.get(4).separatorBefore());
        assertEquals(List.of("all", "addAnother"), list.menu("network:WHATSAPP").stream().map(MenuItem::id).toList(),
                "one account, no step: neither accounts nor older chats");
        assertEquals(List.of(), list.menu("network:MATRIX"), "Matrix isn't a bridge: no menu");

        list.act(tg, "account:b", "").get();
        assertEquals(Network.TELEGRAM, place.place().network());
        assertEquals("b", place.place().accountId());
        list.act(tg, "all", "").get();
        assertNull(place.place().accountId());
        list.act(tg, LoadOlderChats.OFFER, "").get();
        assertEquals(new Sheet(Sheet.Kind.OLDER_CHATS, Network.TELEGRAM, ""), place.place().sheet());
        list.act(tg, "addAnother", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.TELEGRAM, SignIns.PAGE), place.place().sheet());

        svc.tell(new OlderChats.Loading(Network.TELEGRAM, OlderChats.Stage.ASKING, 0, 0, 1, Map.of()));
        MenuItem running = MenuItem.find(list.menu(tg), LoadOlderChats.OFFER);
        assertEquals(I18n.t("olderChats.menu.loading"), java.util.Objects.requireNonNull(running).label());
        assertFalse(running.enabled(), "disabled while a run goes");
        ExecutionException refused = assertThrows(ExecutionException.class, () -> list.act(tg, LoadOlderChats.OFFER, "").get());
        assertEquals(I18n.t("menu.gone"), app.unichat.Present.of(refused.getCause()).getMessage());
    }

    @Test
    void theGearOpensCloudWhileFilesGoUp() {
        FakeCloud cloud = new FakeCloud();
        views.useSession(new FakeSession(cloud));
        RailButton gear = list.rail().settings();
        assertEquals(-1, gear.ring(), "nothing going up: no ring");
        assertEquals(I18n.t("rail.settings"), gear.label());
        list.choose("settings");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, views.book().listed().getFirst().id()), place.place().sheet(), "the first page");

        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        CloudSync.Status up = new CloudSync.Status(true, NOW, null, 0, 9,
                new CloudSync.Activity(CloudSync.Step.UPLOADING, 2, 12, "foto.jpg", 450, 1000, 2_400_000), 0, null, 0, null);
        cloud.status(up);
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get(), "the cloud moving is told as the list changing");
        gear = list.rail().settings();
        assertEquals(CloudTexts.ring(up), gear.ring());
        assertEquals(String.join("\n", CloudTexts.menuLines(up, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC))), gear.label(), "hovering says what it's doing");
        assertTrue(gear.a11y().startsWith(I18n.t("rail.settings")), gear.a11y());
        assertTrue(gear.a11y().contains(CloudTexts.menuLines(up, java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC)).getFirst()), gear.a11y());
        list.choose("settings");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "cloud"), place.place().sheet(), "files going up: straight on the cloud");

        list.choose("addAccount");
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, null, "accounts"), place.place().sheet());
        list.onChanged(null);
        assertEquals(0, cloud.listening(), "nobody listening, the cloud isn't heard");
    }

    /** Which account speaks for a network never depends on the order the accounts come in. */
    @Test
    void theWorstAccountSpeaksWhateverTheirOrder() {
        svc.setAccounts(account("a", Network.WHATSAPP, AccountStatus.NOT_AVAILABLE), account("b", Network.WHATSAPP, AccountStatus.CONNECTED));
        RailButton first = button(Network.WHATSAPP);
        svc.setAccounts(account("b", Network.WHATSAPP, AccountStatus.CONNECTED), account("a", Network.WHATSAPP, AccountStatus.NOT_AVAILABLE));
        RailButton second = button(Network.WHATSAPP);
        assertEquals(first.label(), second.label());
        assertEquals(first.mark(), second.mark());
        assertEquals(RailButton.Mark.RECOVERING, second.mark(), "the one not available speaks");
    }

    /** A network's menu item that names an account it doesn't have is refused: the menu, worked out again, never offered it. */
    @Test
    void anAccountTheMenuNeverOfferedIsRefused() throws Exception {
        svc.setAccounts(account("wa1", Network.WHATSAPP, AccountStatus.CONNECTED), account("wa2", Network.WHATSAPP, AccountStatus.CONNECTED));
        WindowState.Place before = place.place();
        var e = assertThrows(ExecutionException.class,
                () -> list.act("network:WHATSAPP", "account:made-up", "").get());
        assertEquals(I18n.t("menu.gone"), app.unichat.Present.message(e));
        assertEquals(before, place.place());
    }
}
