package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.NewChat;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Contact;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** New chat as the core runs it for one window: networks, accounts, the search, a typed identifier and the room's wait. */
class NewChatsTest {
    private static final Contact ANA = new Contact("ana", "Ana Restrepo", List.of("tel:+573001112233"), null, null);
    private static final Contact BETO = new Contact("beto", "Beto", List.of("@beto"), null, null);
    private static final Contact ANABEL = new Contact("anabel", "Anabel", List.of(), null, null);
    private static final Contact ANDRES = new Contact("andres", "Andrés", List.of(), null, null);
    private static final Contact ANASTASIA = new Contact("anastasia", "Anastasia", List.of(), null, null);

    private final ContactsService svc = new ContactsService();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    /** Run once as the room's wait asks for its timer, inside the code's step that asks it (a race staged there). */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable Runnable> beforeTimer = new java.util.concurrent.atomic.AtomicReference<>();
    private final app.unichat.support.Later hooked = (ms, r) -> {
        Runnable h = ms == NewChats.ROOM_WAIT_MS ? beforeTimer.getAndSet(null) : null;
        if (h != null) h.run();
        return later.after(ms, r);
    };
    private final WindowViews views = WindowViews.start(svc, states, hooked, Clock.fixed(Instant.parse("2030-03-04T12:30:00Z"), ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final NewChat newChat = views.newChat("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final AtomicInteger told = new AtomicInteger();

    @BeforeEach
    void listen() {
        views.toasts().listen("w", t -> toasts.add(t.text()));
        newChat.onChanged(told::incrementAndGet);
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Account account(String id, Network n, String label, AccountStatus s) {
        return new Account(id, n, label, s, null);
    }

    /** The sheet opened as the list's "new chat" opens it. */
    private void open() {
        views.list("w").choose("newChat");
    }

    private List<String> names() {
        return newChat.view().rows().stream().map(NewChat.ContactRow::name).toList();
    }

    private static List<String> ids(List<ChatList.Choice> choices) {
        return choices.stream().map(ChatList.Choice::id).toList();
    }

    private static String on(List<ChatList.Choice> choices) {
        return choices.stream().filter(ChatList.Choice::on).map(ChatList.Choice::id).findFirst().orElse("");
    }

    /** WhatsApp with Ana, Beto and Anabel, opened. */
    private void whatsApp() {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED));
        svc.contactsOf(Network.WHATSAPP, ANA, BETO, ANABEL);
        open();
    }

    @Test
    void onlyConnectedNetworksAndTheirAccountsAreOffered() {
        svc.setAccounts(account("wa1", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED),
                account("tg", Network.TELEGRAM, "Telegram", AccountStatus.NEEDS_LOGIN),
                account("mx", Network.MATRIX, "Matrix", AccountStatus.CONNECTED),
                account("wa2", Network.WHATSAPP, "Trabajo", AccountStatus.CONNECTED),
                account("sg", Network.SIGNAL, "Signal", AccountStatus.CONNECTED));
        place.showNetwork(Network.SIGNAL, null);
        open();
        NewChat.NewChatView v = newChat.view();
        assertEquals(List.of("network:SIGNAL", "network:WHATSAPP"), ids(v.networks()), "connected, no Matrix, the list's first");
        assertEquals("network:SIGNAL", on(v.networks()), "and chosen");
        assertEquals(List.of(), v.accounts(), "one account: nothing to choose");
        assertTrue(v.searchable());
        assertEquals(I18n.t("newChat.searchA11y", "Signal"), v.searchA11y());

        newChat.choose("network:WHATSAPP");
        v = newChat.view();
        assertEquals(List.of("account:wa1", "account:wa2"), ids(v.accounts()), "two accounts: each offered");
        assertEquals("account:wa1", on(v.accounts()));
        newChat.choose("account:wa2");
        assertEquals("account:wa2", on(newChat.view().accounts()));
        assertEquals("contacts wa2", svc.calls().getLast(), "the contacts are the account's");

        newChat.choose("network:TELEGRAM");
        newChat.choose("account:sg");
        v = newChat.view();
        assertEquals("network:WHATSAPP", on(v.networks()), "a network not offered changes nothing");
        assertEquals("account:wa2", on(v.accounts()), "nor an account of another network");
        assertTrue(told.get() > 0, "the window was told");
    }

    @Test
    void localMatchesShowAtOnceAndTheBridgesFollowAfterThePause() {
        whatsApp();
        assertEquals(List.of("Ana Restrepo", "Beto", "Anabel"), names(), "nothing typed: every contact");
        newChat.search("a");
        later.runDue(NewChats.PAUSE_MS - 1);
        newChat.search("an");
        assertEquals(List.of("Ana Restrepo", "Anabel"), names(), "the local matches at once");
        assertEquals(List.of(), svc.searches(), "the bridge isn't asked yet");
        assertTrue(newChat.view().busy());
        later.runDue(NewChats.PAUSE_MS);
        assertEquals(List.of("an"), svc.searches().stream().map(ContactsService.Search::query).toList(), "once, for the text typed last");
        svc.searches().getFirst().answer().complete(List.of(ANABEL, ANDRES));
        assertEquals(List.of("Ana Restrepo", "Anabel", "Andrés"), names(), "the bridge's new ones after, each once");
        assertNull(newChat.view().status());
        assertFalse(newChat.view().busy());
        assertEquals("+573001112233", newChat.view().rows().getFirst().detail(), "a number shows without its tel:");
    }

    /** Review Focus 4: typing on while the bridge answers an older search late. */
    @Test
    void aLateAnswerToAnOlderSearchIsDropped() {
        whatsApp();
        newChat.search("an");
        later.runDue(NewChats.PAUSE_MS);
        newChat.search("ana");
        later.runDue(NewChats.PAUSE_MS);
        List<ContactsService.Search> asked = svc.searches();
        assertEquals(List.of("an", "ana"), asked.stream().map(ContactsService.Search::query).toList());
        asked.get(1).answer().complete(List.of(ANASTASIA));
        asked.get(0).answer().complete(List.of(ANDRES));
        assertEquals(List.of("Ana Restrepo", "Anabel", "Anastasia"), names(), "always the rows of the latest text: no Andrés");
    }

    @Test
    void aSearchTheBridgeRefusesOrFailsIsSaid() {
        whatsApp();
        newChat.search("zz");
        later.runDue(NewChats.PAUSE_MS);
        svc.searches().getFirst().answer().completeExceptionally(new IllegalStateException("down"));
        assertEquals(I18n.t("newChat.searchFailed"), newChat.view().status());
        newChat.search("zzz");
        later.runDue(NewChats.PAUSE_MS);
        svc.searches().getLast().answer().completeExceptionally(new UnsupportedOperationException("search"));
        assertEquals(I18n.t("newChat.noSearchShort", "WhatsApp"), newChat.view().status());
        newChat.search("zzzz");
        later.runDue(NewChats.PAUSE_MS);
        assertEquals(2, svc.searches().size(), "a bridge that can't search isn't asked again");
        assertEquals(I18n.t("newChat.noResults"), newChat.view().status());
    }

    @Test
    void aTypedNumberIsOfferedLookedUpAndOpened() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.resolves("+34600112233", new Contact("c34", "+34 600 11 22 33", List.of(), null, null));
        open();
        newChat.search("+34 600 11 22 33");
        NewChat.ContactRow typed = newChat.view().rows().getFirst();
        assertEquals(NewChat.TYPED, typed.id());
        assertEquals(I18n.t("newChat.writeTo", "+34 600 11 22 33"), typed.name());
        newChat.pick(NewChat.TYPED);
        assertTrue(svc.calls().containsAll(List.of("resolve +34600112233", "openDm c34")), svc.calls().toString());
        assertEquals(I18n.t("newChat.creating"), newChat.view().status(), "the bridge makes the room: it comes later");
        assertEquals(Sheet.Kind.NEW_CHAT, place.place().sheet().kind());
        svc.put(ListedService.chat("!dm-c34", Network.TELEGRAM, "+34 600 11 22 33", Instant.EPOCH));
        assertEquals("!dm-c34", place.place().chatId(), "the room arriving opens");
        assertEquals(Sheet.NONE, place.place().sheet(), "and the sheet closes");
    }

    @Test
    void aContactWithAChatOpensItAtOnce() {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED));
        svc.put(ListedService.chat("!mom", Network.WHATSAPP, "Mamá", Instant.EPOCH));
        svc.contactsOf(Network.WHATSAPP, new Contact("mom", "Mamá", List.of(), null, "!mom"));
        open();
        newChat.pick(newChat.view().rows().getFirst().id());
        assertEquals("!mom", place.place().chatId());
        assertEquals(Sheet.NONE, place.place().sheet());
        newChat.pick("contact:nobody");
        assertEquals("!mom", place.place().chatId(), "a row it doesn't have changes nothing");
    }

    @Test
    void aRoomThatTakesLongerThanThirtySecondsIsOnlySaid() {
        whatsApp();
        newChat.pick(newChat.view().rows().getFirst().id());
        later.runDue(NewChats.ROOM_WAIT_MS - 1);
        assertEquals(Sheet.Kind.NEW_CHAT, place.place().sheet().kind(), "still waiting");
        later.runDue(1);
        assertEquals(List.of(I18n.t("newChat.creatingToast")), toasts);
        assertEquals(Sheet.NONE, place.place().sheet());
        svc.put(ListedService.chat("!dm-ana", Network.WHATSAPP, "Ana Restrepo", Instant.EPOCH));
        assertNull(place.place().chatId(), "it never opens later by surprise");
    }

    @Test
    void aSheetClosedWhileTheRoomIsAwaitedNeverOpensIt() {
        whatsApp();
        newChat.pick(newChat.view().rows().getFirst().id());
        place.closeSheet();
        svc.put(ListedService.chat("!dm-ana", Network.WHATSAPP, "Ana Restrepo", Instant.EPOCH));
        assertNull(place.place().chatId(), "closed, it gave up on it");
        later.runDue(NewChats.ROOM_WAIT_MS);
        assertEquals(List.of(), toasts, "and says nothing later");
    }

    @Test
    void theSheetOpenedAgainStartsAfresh() {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED),
                account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.contactsOf(Network.WHATSAPP, ANA, BETO);
        open();
        newChat.choose("network:TELEGRAM");
        newChat.search("ana");
        place.closeSheet();
        open();
        assertEquals("network:WHATSAPP", on(newChat.view().networks()), "the first network again");
        assertEquals(List.of("Ana Restrepo", "Beto"), names(), "nothing typed");
    }

    @Test
    void aContactNotFoundIsSaid() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        open();
        newChat.search("@nadie");
        newChat.pick(NewChat.TYPED);
        assertEquals(I18n.t("newChat.notFound", "@nadie", "Telegram"), newChat.view().status());
        newChat.pick(NewChat.TYPED);
        assertEquals(2, svc.calls().stream().filter(c -> c.startsWith("resolve")).count(), "it can be tried again");
        assertEquals(Sheet.Kind.NEW_CHAT, place.place().sheet().kind(), "the sheet stays to try another");
    }

    @Test
    void onePickAtATime() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        CompletableFuture<Void> bridge = new CompletableFuture<>();
        svc.holdLookups(bridge);
        open();
        newChat.search("@ana");
        newChat.pick(NewChat.TYPED);
        newChat.pick(NewChat.TYPED);
        assertEquals(1, svc.calls().stream().filter(c -> c.startsWith("resolve")).count(), "the second waits for nothing");
        assertEquals(I18n.t("newChat.opening"), newChat.view().status());
        assertTrue(newChat.view().busy());
    }

    @Test
    void aNetworkWithoutSearchSaysSo() {
        svc.setAccounts(account("dc", Network.DISCORD, "Discord", AccountStatus.CONNECTED),
                account("sg", Network.SIGNAL, "Signal", AccountStatus.CONNECTED));
        svc.supports(Network.DISCORD, false, false);
        svc.supports(Network.SIGNAL, false, false);
        open();
        assertEquals(I18n.t("newChat.discordHint"), newChat.view().status());
        assertEquals(List.of(), newChat.view().rows());
        newChat.choose("network:SIGNAL");
        assertEquals(I18n.t("newChat.noSearch", "Signal"), newChat.view().status());
        newChat.search("ana");
        later.runDue(NewChats.PAUSE_MS);
        assertEquals(List.of(), svc.searches(), "nothing asked of a bridge that can't");
    }

    @Test
    void noConnectedNetworkSaysConnectFirst() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.ERROR));
        open();
        NewChat.NewChatView v = newChat.view();
        assertEquals(List.of(), v.networks());
        assertFalse(v.searchable());
        assertEquals(I18n.t("newChat.connectFirst"), v.status());
        newChat.search("ana");
        newChat.pick(NewChat.TYPED);
        assertEquals(List.of(), svc.calls(), "nothing is asked");
    }

    /**
     * A window id that asks for its new chat and never comes back (made up, or a tab gone without its events ending) is
     * let go once as many windows came after as the core keeps places for: its contacts and timers with it.
     */
    @Test
    void aWindowNeverSeenAgainLetsItsNewChatGo() {
        whatsApp();
        assertEquals(3, ((NewChats) newChat).contactsKept());
        for (int i = 0; i < WindowStates.PLACES_KEPT; i++) {
            var _ = views.newChat("other-" + i);
        }
        assertTrue(views.newChatsKept() <= WindowStates.PLACES_KEPT, "no more than the places kept");
        assertEquals(0, ((NewChats) newChat).contactsKept(), "the one used longest ago ended, its contacts let go");
        assertNotSame(newChat, views.newChat("w"), "and back, it starts afresh");
    }

    /** The Java window's new chat is never let go for room by other windows (review: it never started again). */
    @Test
    void aHeldWindowsNewChatIsNeverLetGoForRoom() {
        views.hold("w");
        whatsApp();
        for (int i = 0; i <= WindowStates.PLACES_KEPT; i++) {
            var _ = views.newChat("other-" + i);
        }
        assertSame(newChat, views.newChat("w"), "the same one, still going");
        assertEquals(3, ((NewChats) newChat).contactsKept());
        assertTrue(views.newChatsKept() <= WindowStates.PLACES_KEPT, "the others still bounded");
    }

    /** What the sheet's leaving lets go: the contacts loaded, which a window that never comes back would keep. */
    @Test
    void leavingTheSheetLetsItsContactsGo() {
        whatsApp();
        place.closeSheet();
        assertEquals(0, ((NewChats) newChat).contactsKept());
    }

    /**
     * A pick resolves the text its row was made for, never what was typed since: a search on another thread sets the
     * text first and draws its rows after, and a pick between the two read the new text (staged: the rows of one text,
     * the text already the next).
     */
    @Test
    void aPickResolvesWhatItsRowOfferedNotWhatIsTypedSince() throws Exception {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.resolves("+34600112233", new Contact("c34", "+34 600 11 22 33", List.of(), null, null));
        svc.resolves("+3460011223", new Contact("other", "+34 600 11 22 3", List.of(), null, null));
        open();
        newChat.search("+34 600 11 22 33");
        java.lang.reflect.Field query = NewChats.class.getDeclaredField("query");
        query.setAccessible(true); // NOPMD: AvoidAccessibilityAlteration, the middle of a search (its text set, not its rows) has no seam now that it is one step
        synchronized (newChat) {
            query.set(newChat, "+34 600 11 22 3"); // the next keystroke's text, its rows not drawn yet
        }
        newChat.pick(NewChat.TYPED);
        assertTrue(svc.calls().contains("resolve +34600112233"), "the number the row offered: " + svc.calls());
        assertFalse(svc.calls().contains("resolve +3460011223"), svc.calls().toString());
    }

    /**
     * The sheet left as the room's wait begins (after the wait is set, before its listener is on the service): the end
     * found nothing to take away, so the listener stayed on the service for the session.
     */
    @Test
    void aSheetLeftAsTheWaitBeginsLeavesNoListener() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.resolves("+34600112233", new Contact("c34", "+34 600 11 22 33", List.of(), null, null));
        open();
        newChat.search("+34 600 11 22 33");
        int before = svc.listeners();
        svc.beforeNextListener(place::closeSheet);
        newChat.pick(NewChat.TYPED);
        assertEquals(Sheet.NONE, place.place().sheet());
        assertEquals(before, svc.listeners(), "the wait's listener went with the sheet");
    }

    /** A second pick between the room given and its wait set (a double Enter) opens nothing more. */
    @Test
    void aSecondPickWhileTheRoomIsGivenOpensNoSecondChat() {
        svc.setAccounts(account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED));
        svc.resolves("+34600112233", new Contact("c34", "+34 600 11 22 33", List.of(), null, null));
        open();
        newChat.search("+34 600 11 22 33");
        beforeTimer.set(() -> newChat.pick(NewChat.TYPED)); // the room wait's timer: asked as the wait is set
        newChat.pick(NewChat.TYPED);
        assertEquals(1, svc.calls().stream().filter(c -> c.startsWith("openDm")).count(), svc.calls().toString());
    }

    /** The contacts that can't be asked are said as a failure, not as a network that can't search. */
    @Test
    void contactsThatCantBeLoadedSaySo() {
        svc.setAccounts(account("wa", Network.WHATSAPP, "Personal", AccountStatus.CONNECTED));
        svc.contactsFail();
        open();
        assertEquals(I18n.t("newChat.loadFailed"), newChat.view().status());
        assertEquals(List.of(), newChat.view().rows());
    }

    /** What a screen reader says for a row is the core's: the name, then what tells it apart. */
    @Test
    void eachRowSaysWhatAScreenReaderReads() {
        whatsApp();
        NewChat.ContactRow ana = newChat.view().rows().stream().filter(r -> r.name().equals("Ana Restrepo")).findFirst().orElseThrow();
        assertEquals("Ana Restrepo, " + ana.detail(), ana.a11y());
        assertFalse(ana.detail().isEmpty(), "Ana has a number to tell her apart");
    }
}
