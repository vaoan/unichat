package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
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
import java.util.concurrent.atomic.AtomicInteger;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each window's chat list as the core draws it ({@code chatList}): its rows, views, choices and favorites. */
class ChatListsTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private final ListedService svc = new ListedService();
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

    /** A server {@code id} holding {@code channels}. */
    private static Chat server(String id, Network n, String title, String... channels) {
        Chat s = chat(id, n, title, Instant.EPOCH);
        s.setSpace(true);
        s.setSpaceChildren(List.of(channels));
        return s;
    }

    private static Account account(String id, Network n, AccountStatus status) {
        return new Account(id, n, id, status, null);
    }


    private List<String> ids() {
        return list.view().rows().stream().map(ChatList.Row::id).toList();
    }

    @Test
    void theInboxIsTheCoresOrderWithAServerAsOneRow() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        Chat b = chat("!b", Network.WHATSAPP, "Beto", NOW.minusSeconds(600));
        Chat general = chat("!general", Network.DISCORD, "#general", NOW.minusSeconds(30));
        general.setLastPreview("hola");
        general.setUnreadCount(3);
        Chat random = chat("!random", Network.DISCORD, "#random", NOW.minusSeconds(900));
        random.setUnreadCount(2);
        svc.put(a, b, general, random, server("!srv", Network.DISCORD, "Juegos", "!general", "!random"));
        List<String> core = InboxRows.build(svc.chats(), ChatFilter.of(place.place()), Map.of()).rows().stream().map(Chat::id).toList();
        assertEquals(core, ids());
        assertEquals(List.of("!srv", "!a", "!b"), ids(), "the server stands for its channels, at the newest's time");
        ChatList.Row srv = list.view().rows().getFirst();
        assertEquals(ChatList.Kind.SERVER, srv.kind());
        assertEquals("#general: hola", srv.preview());
        assertEquals(new ChatList.Badge(Formats.badge(5), false, false), srv.badge());
        assertTrue(srv.unread());
    }

    @Test
    void eachViewHasItsTitleAndEmptyText() {
        svc.setAccounts(account("t", Network.TELEGRAM, AccountStatus.CONNECTED));
        place.show(View.ARCHIVED);
        assertEquals(I18n.t("chatList.empty.noArchived"), list.view().empty());
        assertEquals(I18n.t("chatList.title.archived"), list.view().title());
        place.show(View.UNREAD);
        assertEquals(I18n.t("chatList.empty.allRead"), list.view().empty());
        place.search("zz");
        assertEquals(I18n.t("chatList.empty.noResults", "zz"), list.view().empty());
        assertTrue(list.view().empty().contains("«zz»"));
        place.search("");
        place.show(View.INBOX);
        assertEquals(I18n.t("chatList.empty.none"), list.view().empty());
        svc.setAccounts();
        assertEquals(I18n.t("chatList.empty.noNetwork"), list.view().empty(), "no connected account");
        place.show(View.FOLDERS);
        assertEquals(I18n.t("chatList.title.folders"), list.view().title());
        assertFalse(list.view().offersNewChat(), "beside the folders, + would read as a new folder");
        place.showNetwork(Network.TELEGRAM, null);
        assertEquals(Network.TELEGRAM.displayName(), list.view().title(), "a network shown titles the list");
        assertTrue(list.view().offersNewChat());
    }

    @Test
    void theFiltersAndAccountsAreChoices() {
        Chat one = chat("!1", Network.TELEGRAM, "Uno", NOW);
        one.setAccountId("a1");
        Chat two = chat("!2", Network.TELEGRAM, "Dos", NOW);
        two.setAccountId("a2");
        svc.put(one, two);
        svc.setAccounts(account("a1", Network.TELEGRAM, AccountStatus.CONNECTED), account("a2", Network.TELEGRAM, AccountStatus.CONNECTED));
        List<ChatList.Choice> filters = list.view().filters();
        assertEquals(List.of("view:INBOX", "view:UNREAD", "view:FAVORITES", "view:LOW_PRIORITY"), filters.stream().map(ChatList.Choice::id).toList());
        assertEquals(List.of(true, false, false, false), filters.stream().map(ChatList.Choice::on).toList());
        place.show(View.LOW_PRIORITY);
        assertEquals(List.of(false, false, false, true), list.view().filters().stream().map(ChatList.Choice::on).toList());
        place.show(View.INBOX);
        assertEquals(List.of(), list.view().accounts(), "no network shown: no accounts");
        place.showNetwork(Network.TELEGRAM, "a2");
        List<ChatList.Choice> accounts = list.view().accounts();
        assertEquals(List.of("account:", "account:a1", "account:a2"), accounts.stream().map(ChatList.Choice::id).toList());
        assertEquals(List.of(false, false, true), accounts.stream().map(ChatList.Choice::on).toList());
        place.search("Uno");
        assertEquals(List.of(), list.view().accounts(), "not while searching");
        place.search("");
        Chat unknown = chat("!3", Network.TELEGRAM, "Tres", NOW);
        svc.put(unknown);
        assertEquals(List.of(), list.view().accounts(), "a chat whose account isn't known: the choice would hide it");
        unknown.setAccountId("a1");
        svc.setAccounts(account("a1", Network.TELEGRAM, AccountStatus.CONNECTED));
        assertEquals(List.of(), list.view().accounts(), "one account: nothing to choose");
    }

    @Test
    void favoritesOnlyInTheInboxUnsearched() {
        Chat fav = chat("!fav", Network.TELEGRAM, "Andrés Pérez", NOW);
        fav.setFavorite(true);
        svc.put(fav, chat("!other", Network.WHATSAPP, "Otro", NOW));
        String folder = svc.createFolder("Familia");
        svc.setFolderFavorite(folder, true);
        List<ChatList.Tile> tiles = list.view().favorites();
        assertEquals(List.of("!fav", "folder:" + folder), tiles.stream().map(ChatList.Tile::rowId).toList());
        assertEquals("Andrés", tiles.getFirst().name());
        assertEquals("Andrés Pérez", tiles.getFirst().whole());
        assertEquals(ChatList.Kind.FOLDER, tiles.get(1).kind());
        assertEquals(I18n.n("chatList.favoritesMoreA11y", 2), tiles.getFirst().moreA11y(), "cut before the first, both are more");
        assertEquals(I18n.n("chatList.favoritesMoreA11y", 1), tiles.get(1).moreA11y());
        place.showNetwork(Network.TELEGRAM, null);
        assertEquals(List.of("!fav"), list.view().favorites().stream().map(ChatList.Tile::rowId).toList(), "favorite folders only with no network");
        place.showNetwork(null, null);
        place.show(View.UNREAD);
        assertEquals(List.of(), list.view().favorites());
        place.show(View.INBOX);
        place.search("And");
        assertEquals(List.of(), list.view().favorites(), "not while searching");
    }

    @Test
    void recoverIsOfferedOnlyWithNoAccountAndACloud() {
        assertFalse(list.view().offersRecover(), "no bridge, no cloud");
        svc.bridged(true);
        assertFalse(list.view().offersRecover(), "no cloud");
        views.useSession(new FakeSession(ListedService.aCloud()));
        assertTrue(list.view().offersRecover(), "a fresh computer with a cloud");
        svc.setAccounts(account("w", Network.WHATSAPP, AccountStatus.NEEDS_LOGIN));
        assertFalse(list.view().offersRecover(), "an account waiting to sign in again: not a fresh computer");
        svc.setAccounts();
        svc.bridged(false);
        assertFalse(list.view().offersRecover(), "nothing to sign in through");
        svc.bridged(true);
        views.useSession(new FakeSession());
        assertFalse(list.view().offersRecover());
    }

    @Test
    void anOfferIsAServerToAddAndAChannelNotJoinedIsToJoin() {
        svc.offer(Network.DISCORD, new ChatService.GroupOffer("g1", "Juegos"));
        svc.put(chat("!a", Network.TELEGRAM, "Ana", NOW), chat("!general", Network.DISCORD, "#general", NOW),
                server("!srv", Network.DISCORD, "Servidor", "!general", "!missing"));
        ChatList.Row offer = list.view().rows().getLast();
        assertEquals("offer:g1", offer.id());
        assertEquals(ChatList.Kind.OFFER, offer.kind());
        assertEquals(I18n.t("chatRow.offer"), offer.preview());
        assertNull(offer.badge());
        place.show(View.UNREAD);
        assertFalse(ids().contains("offer:g1"), "only in the inbox");
        place.show(View.INBOX);
        place.openSpace("!srv");
        ChatList.ChatListView inside = list.view();
        assertEquals("Servidor", java.util.Objects.requireNonNull(inside.header()).title());
        assertEquals(I18n.t("chatList.backToInbox"), inside.header().back());
        ChatList.Row toJoin = inside.rows().getLast();
        assertEquals("!missing", toJoin.id());
        assertEquals(ChatList.Kind.UNJOINED, toJoin.kind());
        assertEquals(I18n.t("chatRow.tapToJoin"), toJoin.preview());
        assertNull(toJoin.badge());
        assertEquals(List.of(), inside.filters(), "a server covers the filters");
        list.choose("back");
        assertNull(place.place().spaceId());
    }

    @Test
    void manyChangesInARowTellEachWindowOnce() {
        AtomicInteger told = new AtomicInteger();
        AtomicInteger other = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        views.list("x").onChanged(other::incrementAndGet);
        for (int i = 0; i < 10; i++) svc.told();
        assertEquals(0, told.get(), "nothing before the gap");
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get());
        assertEquals(1, other.get(), "every window, once");
        place.show(View.UNREAD);
        assertEquals(2, told.get(), "the window moving is told at once");
        assertEquals(1, other.get(), "only to that window");
        list.onChanged(null);
        views.list("x").onChanged(null);
        svc.told();
        assertEquals(0, later.pending(), "nobody listening: nothing waits");
    }

    /** A busy account's syncs (someone typing, a receipt) change nothing a list shows: the window isn't told to ask again. */
    @Test
    void aChangeThatLeavesTheListAndTheRailAsTheyWereIsNotTold() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        svc.put(a, chat("!b", Network.WHATSAPP, "Beto", NOW.minusSeconds(600)));
        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        var _ = list.view();
        var _ = list.rail();
        for (int i = 0; i < 20; i++) {
            svc.told();
            later.runDue(ListChanges.GAP_MS);
        }
        assertEquals(0, told.get(), "twenty changes that change nothing shown: the window has it all");
        a.setLastPreview("¿vienes?");
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get(), "a row that reads otherwise is told");
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(2, told.get(), "and again until the window asks for it");
        var _ = list.view();
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(2, told.get(), "asked: it has it");
        a.setUnreadCount(4);
        var _ = list.view(); // the list may read alike, the rail's badge not
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(3, told.get(), "a rail that reads otherwise is told too");
    }

    /** A move of the window is always told: the window draws its place (a sheet) from the list's tell, whatever the list reads. */
    @Test
    void aMoveTheListDoesNotShowIsToldStill() {
        svc.put(chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60)));
        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        var _ = list.view();
        var _ = list.rail();
        place.showSheet(new WindowState.Sheet(WindowState.Sheet.Kind.OLDER_CHATS, null, ""));
        assertEquals(1, told.get(), "the sheet is the window's to draw: told though its list reads as it did");
        place.closeSheet();
        assertEquals(2, told.get());
    }

    /** A window told and not asking since (hidden in the tray) is told again at each change, nothing built to see. */
    @Test
    void aWindowToldThatHasNotAskedIsToldAgainWithoutLooking() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        svc.put(a);
        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        var _ = list.view();
        var _ = list.rail();
        a.setLastPreview("¿vienes?");
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get());
        int looked = views.listChanges().looks();
        for (int i = 0; i < 3; i++) {
            svc.told();
            later.runDue(ListChanges.GAP_MS);
        }
        assertEquals(4, told.get(), "told each change, as before");
        assertEquals(looked, views.listChanges().looks(), "and nothing built to see whether it would draw otherwise");
        var _ = list.view();
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(4, told.get(), "asked: looked at again, and alike");
    }

    /** A change while the list is being answered is told: what the window gets may be older than it. */
    @Test
    void aChangeWhileTheListIsAnsweredIsToldStill() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        a.setLastPreview("hola");
        AtomicInteger told = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean armed = new java.util.concurrent.atomic.AtomicBoolean();
        ListedService racing = new ListedService() {
            @Override public @org.jspecify.annotations.Nullable BridgeAccess bridgeAccess() { // asked once the rows are built
                if (armed.getAndSet(false)) {
                    a.setLastPreview("hola"); // back to what the window was last answered…
                    told(); // …told while the newer list is still on its way
                    later.runDue(ListChanges.GAP_MS);
                }
                return super.bridgeAccess();
            }
        };
        racing.put(a);
        WindowViews v = WindowViews.start(racing, WindowStates.inMemory(), later, Clock.fixed(NOW, ZoneOffset.UTC));
        ChatList l = v.list("w");
        l.onChanged(told::incrementAndGet);
        var _ = l.view();
        var _ = l.rail();
        a.setLastPreview("escribiendo…");
        armed.set(true);
        var _ = l.view(); // answers "escribiendo…", which is no longer so
        assertEquals(1, told.get(), "the window holds a list older than the change: told");
        racing.stop();
    }

    /** The core reading a list for a menu is no answer to the window: the change it holds is told still. */
    @Test
    void aMenuThatReadsTheListLeavesTheWindowToldOfTheChange() {
        Chat general = chat("!general", Network.DISCORD, "#general", NOW.minusSeconds(30));
        svc.put(general, server("!srv", Network.DISCORD, "Juegos", "!general"));
        place.openSpace("!srv");
        AtomicInteger told = new AtomicInteger();
        list.onChanged(told::incrementAndGet);
        var _ = list.view();
        var _ = list.rail();
        told.set(0);
        general.setLastPreview("¿vienes?"); // the rail reads alike: only the list differs
        var _ = list.menu("header"); // the server's actions, read by the core from its channels as they are now
        svc.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(1, told.get(), "the window still holds the list without the new preview");
    }

    /** A window that stops listening while a change is looked at hears nothing of it, and nothing is kept for it. */
    @Test
    void aWindowThatStopsListeningWhileAChangeIsLookedAtIsNotTold() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60));
        AtomicInteger told = new AtomicInteger();
        java.util.concurrent.atomic.AtomicReference<@org.jspecify.annotations.Nullable ChatList> leaving = new java.util.concurrent.atomic.AtomicReference<>();
        ListedService racing = new ListedService() {
            @Override public java.util.List<Chat> chats() {
                ChatList l = leaving.getAndSet(null);
                if (l != null) l.onChanged(null); // the window goes while its list is built to compare
                return super.chats();
            }
        };
        racing.put(a);
        WindowViews v = WindowViews.start(racing, WindowStates.inMemory(), later, Clock.fixed(NOW, ZoneOffset.UTC));
        ChatList l = v.list("w");
        l.onChanged(told::incrementAndGet);
        var _ = l.view();
        var _ = l.rail();
        a.setLastPreview("¿vienes?");
        leaving.set(l);
        racing.told();
        later.runDue(ListChanges.GAP_MS);
        assertEquals(0, told.get(), "it left");
        assertEquals(0, v.listChanges().kept(), "and nothing waits for it");
        racing.stop();
    }

    /** A window that asks without listening isn't kept: nothing will be compared with what it was answered. */
    @Test
    void aWindowThatDoesNotListenKeepsNothingAnswered() {
        svc.put(chat("!a", Network.TELEGRAM, "Ana", NOW.minusSeconds(60)));
        var _ = views.list("solo").view();
        var _ = views.list("solo").rail();
        assertEquals(0, views.listChanges().kept());
    }

    @Test
    void aListAskedAgainWithNothingChangedBuildsNoTree() {
        svc.put(chat("!general", Network.DISCORD, "#general", NOW.minusSeconds(30)), server("!srv", Network.DISCORD, "Juegos", "!general"));
        list.onChanged(() -> { });
        var _ = list.view();
        int built = views.trees().builds();
        for (int i = 0; i < 5; i++) {
            var _ = list.view();
            svc.told();
            later.runDue(ListChanges.GAP_MS);
        }
        assertEquals(built, views.trees().builds(), "the servers' tree is built once per change");
    }

    @Test
    void aChoiceMovesThePlace() {
        svc.setAccounts(account("a1", Network.TELEGRAM, AccountStatus.CONNECTED), account("a2", Network.TELEGRAM, AccountStatus.CONNECTED));
        place.showNetwork(Network.TELEGRAM, null);
        list.choose("view:UNREAD");
        assertEquals(View.UNREAD, place.place().view());
        list.choose("account:a2");
        assertEquals("a2", place.place().accountId());
        list.choose("account:");
        assertNull(place.place().accountId());
        list.choose("newChat");
        assertEquals(new WindowState.Sheet(WindowState.Sheet.Kind.NEW_CHAT, Network.TELEGRAM, ""), place.place().sheet());
        WindowState.Place before = place.place();
        list.choose("nothing:known");
        assertEquals(before, place.place(), "an id it doesn't know changes nothing");
    }

    @Test
    void anOfferClickedIsAddedSayingSo() {
        svc.offer(Network.DISCORD, new ChatService.GroupOffer(MockChatService.OFFERED_GUILD_ID, "Juegos"));
        List<String> toasts = new java.util.concurrent.CopyOnWriteArrayList<>();
        views.toasts().listen("w", t -> toasts.add(t.text()));
        assertTrue(ids().contains("offer:" + MockChatService.OFFERED_GUILD_ID));
        list.open("offer:" + MockChatService.OFFERED_GUILD_ID);
        assertEquals(I18n.t("spaces.adding", "Juegos"), toasts.getFirst());
    }

    /** A folder deleted while open shows the names, and the place lets it go for every window that comes back. */
    @Test
    void aFolderGoneIsLetGo() {
        String folder = svc.createFolder("Trabajo");
        place.openFolder(folder);
        assertEquals("Trabajo", java.util.Objects.requireNonNull(list.view().header()).title());
        svc.deleteFolder(folder);
        assertNull(list.view().header(), "the names again");
        assertNull(place.place().folderId(), "the core let it go");
        assertEquals(View.FOLDERS, place.place().view());
    }

    /**
     * A choice the list doesn't offer now changes nothing, whatever window sends it: an account the network doesn't
     * have, new chat or recovering where they aren't offered, a network the rail doesn't show.
     */
    @Test
    void aChoiceNotOfferedChangesNothing() {
        svc.setAccounts(account("tg", Network.TELEGRAM, AccountStatus.CONNECTED));
        svc.put(chat("!a", Network.TELEGRAM, "Ana", NOW));
        place.showNetwork(Network.TELEGRAM, null);
        WindowState.Place before = place.place();
        list.choose("account:made-up");
        list.choose("recover");
        list.choose("network:SIGNAL");
        list.choose("back");
        assertEquals(before, place.place(), "none of them was offered");
        list.choose("view:UNREAD");
        assertEquals(WindowState.View.UNREAD, place.place().view(), "one offered still is");
    }

    /** ⌘1–4 and the command bar go to a list from anywhere: the core shows it with its search cleared, no window's rule. */
    @Test
    void goingToAListShowsItWithItsSearchCleared() {
        place.show(View.FOLDERS);
        place.search("ana");
        list.choose(ChatList.GO_PREFIX + View.UNREAD.name());
        assertEquals(View.UNREAD, place.place().view());
        assertEquals("", place.place().search());
    }
}
