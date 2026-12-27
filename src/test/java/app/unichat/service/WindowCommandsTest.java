package app.unichat.service;

import app.unichat.api.Commands;
import app.unichat.api.Commands.Offer;
import app.unichat.api.Core;
import app.unichat.api.KeyAction;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.IntStream;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One window's command bar as the core finds it, and what a key's action does on the core's side. */
class WindowCommandsTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");
    private static final OlderChats.Plan TELEGRAM = new OlderChats.Plan(Network.TELEGRAM, 100, true, false, false, null);

    private final OlderService svc = new OlderService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.fixed(NOW, ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final Commands commands = views.roles("w").commands();
    private final List<String> toasts = new CopyOnWriteArrayList<>();

    WindowCommandsTest() {
        views.bars("w").onToast(t -> toasts.add(t.text()));
    }

    @AfterEach
    void stop() {
        Core.preferences().setFontScale(1.0);
        WindowViews.forget(svc);
        svc.stop();
    }

    private void chats(int n) {
        svc.put(IntStream.range(0, n).mapToObj(i -> chat("c" + i, Network.TELEGRAM, "Chat " + i, NOW.minusSeconds(i))).toArray(Chat[]::new));
    }

    private static List<String> commandLabels(List<Offer> offers) {
        return offers.stream().filter(o -> o.chatId() == null).map(Offer::label).toList();
    }

    @Test
    void noQueryOffersSixChatsThenEveryCommand() {
        chats(10);
        List<Offer> offers = commands.find("");
        assertEquals(List.of("c0", "c1", "c2", "c3", "c4", "c5"), offers.stream().map(Offer::chatId).limit(6).toList());
        assertEquals(offers.getFirst().label(), java.util.Objects.requireNonNull(offers.getFirst().chat()).title(), "the chat itself: a row draws it as it came");
        assertEquals(List.of(I18n.t("main.cmd.inbox"), I18n.t("main.cmd.unread"), I18n.t("main.cmd.favorites"), I18n.t("main.cmd.lowPriority"),
                I18n.t("main.cmd.archived"), I18n.t("main.cmd.folders"), I18n.t("main.cmd.newChat"), I18n.t("main.cmd.accounts"),
                I18n.t("main.cmd.addAccount"), I18n.t("main.cmd.settings"), I18n.t("main.cmd.logout")), commandLabels(offers));
        assertEquals(6 + 11, offers.size());
        Offer newChat = offers.stream().filter(o -> o.action() == KeyAction.NEW_CHAT).findFirst().orElseThrow();
        assertEquals(Core.keys().keysOf(KeyAction.NEW_CHAT), newChat.hint(), "a command says its keys");
        assertEquals(Network.TELEGRAM.displayName(), offers.getFirst().hint(), "a chat says its network");
        assertEquals(KeyAction.NONE, offers.getFirst().action());
        assertEquals(offers.size(), offers.stream().map(Offer::id).distinct().count(), "each offer its own id");
    }

    @Test
    void aQueryFindsUpToThirtyChatsAndTheCommandsThatSayIt() {
        chats(40);
        List<Offer> chatOffers = commands.find("chat").stream().filter(o -> o.chatId() != null).toList();
        assertEquals(30, chatOffers.size());
        assertEquals(List.of(I18n.t("main.cmd.newChat")), commandLabels(commands.find(I18n.t("main.cmd.newChat").toUpperCase(java.util.Locale.ROOT))),
                "matched as the list's search matches: case and accents aside");
        assertEquals(List.of(), commands.find("zzzz"));
    }

    @Test
    void aServerIsNeverOfferedAsAChat() {
        Chat server = chat("s", Network.DISCORD, "Servidor Unichat", NOW);
        server.setSpace(true);
        svc.put(server, chat("c", Network.DISCORD, "Servidor general", NOW.minusSeconds(1)));
        for (String q : List.of("serv", "")) {
            assertEquals(List.of("c"), commands.find(q).stream().map(Offer::chatId).filter(java.util.Objects::nonNull).toList(), q);
        }
    }

    @Test
    void anArchivedChatSaysSo() {
        Chat c = chat("a", Network.WHATSAPP, "Viejo", NOW);
        c.setArchived(true);
        svc.put(c);
        assertEquals(I18n.t("commandBar.archivedIn", Network.WHATSAPP.displayName()), commands.find("").getFirst().hint());
    }

    @Test
    void loadOlderIsOfferedOnlyWhileTheCoreOffersIt() {
        svc.setAccounts(new Account("tg", Network.TELEGRAM, "Telegram", AccountStatus.CONNECTED, null));
        assertFalse(commandLabels(commands.find("")).contains(I18n.t("olderChats.menu")), "no step: not offered");
        svc.plans(TELEGRAM);
        assertTrue(commandLabels(commands.find("")).contains(I18n.t("olderChats.menu")));
        svc.tell(new OlderChats.Loading(Network.TELEGRAM, OlderChats.Stage.ASKING, 0, 0, 1, Map.of()));
        assertEquals(11, commandLabels(commands.find("")).size(), "a run under way: the bar has no disabled entries");
        svc.tell(null);

        place.showNetwork(Network.TELEGRAM, null);
        assertTrue(commands.run(KeyAction.LOAD_OLDER));
        assertEquals(new Sheet(Sheet.Kind.OLDER_CHATS, Network.TELEGRAM, ""), place.place().sheet(), "the sheet, for the network shown");
    }

    @Test
    void theViewsAndNewChatMoveThePlace() {
        place.search("x");
        assertTrue(commands.run(KeyAction.VIEW_UNREAD));
        assertEquals(View.UNREAD, place.place().view());
        assertEquals("", place.place().search(), "a list chosen starts unsearched");
        for (var v : Map.of(KeyAction.VIEW_INBOX, View.INBOX, KeyAction.VIEW_FAVORITES, View.FAVORITES,
                KeyAction.VIEW_LOW_PRIORITY, View.LOW_PRIORITY, KeyAction.VIEW_ARCHIVED, View.ARCHIVED).entrySet()) {
            assertTrue(commands.run(v.getKey()));
            assertEquals(v.getValue(), place.place().view());
        }
        assertTrue(commands.run(KeyAction.NEW_CHAT));
        assertEquals(Sheet.Kind.NEW_CHAT, place.place().sheet().kind());
    }

    @Test
    void archiveAndReadActOnTheOpenChatAndSaySo() {
        Chat c = chat("c", Network.TELEGRAM, "Ana", NOW);
        c.setUnreadCount(2);
        svc.put(c);
        assertTrue(commands.run(KeyAction.ARCHIVE), "no chat open: nothing, and nothing for the window either");
        assertEquals(List.of(), toasts);

        place.open("c");
        assertTrue(commands.run(KeyAction.ARCHIVE));
        assertTrue(java.util.Objects.requireNonNull(svc.chat("c")).archived());
        assertTrue(commands.run(KeyAction.ARCHIVE));
        assertFalse(java.util.Objects.requireNonNull(svc.chat("c")).archived());
        assertEquals(List.of(I18n.t("windowShortcuts.archived"), I18n.t("windowShortcuts.unarchived")), toasts);

        assertTrue(commands.run(KeyAction.TOGGLE_READ));
        assertFalse(java.util.Objects.requireNonNull(svc.chat("c")).isUnread(), "unread: read");
        assertTrue(commands.run(KeyAction.TOGGLE_READ));
        assertTrue(java.util.Objects.requireNonNull(svc.chat("c")).isUnread(), "read: marked unread");
    }

    @Test
    void zoomSetsTheTextSizeAndSaysIt() {
        Core.preferences().setFontScale(1.0);
        assertTrue(commands.run(KeyAction.ZOOM_IN));
        assertEquals(1.1, Core.preferences().fontScale(), 1e-9);
        assertTrue(commands.run(KeyAction.ZOOM_OUT));
        assertTrue(commands.run(KeyAction.ZOOM_OUT));
        assertEquals(0.9, Core.preferences().fontScale(), 1e-9);
        assertTrue(commands.run(KeyAction.ZOOM_RESET));
        assertEquals(1.0, Core.preferences().fontScale(), 1e-9);
        assertEquals(List.of(I18n.t("windowShortcuts.textSize", 110), I18n.t("windowShortcuts.textSize", 100),
                I18n.t("windowShortcuts.textSize", 90), I18n.t("windowShortcuts.textSize", 100)), toasts);
    }

    @Test
    void theWindowsOwnAreLeftToIt() {
        for (KeyAction a : List.of(KeyAction.NONE, KeyAction.SETTINGS, KeyAction.ACCOUNTS, KeyAction.ADD_ACCOUNT, KeyAction.LOG_OUT,
                KeyAction.FOLDERS, KeyAction.COMMAND_BAR, KeyAction.NEXT_ZONE, KeyAction.REPLY, KeyAction.SEND)) {
            assertFalse(commands.run(a), a.name());
        }
        assertNull(place.place().chatId());
        assertEquals(Sheet.NONE, place.place().sheet(), "nothing moved");
    }

    @Test
    void whatIsTheCoresIsSaidOnceAndRunDoesExactlyThat() {
        for (KeyAction a : KeyAction.values()) assertEquals(a.core(), commands.run(a), a.name());
        assertEquals(java.util.EnumSet.of(KeyAction.NEW_CHAT, KeyAction.ARCHIVE, KeyAction.TOGGLE_READ, KeyAction.ZOOM_IN, KeyAction.ZOOM_OUT,
                KeyAction.ZOOM_RESET, KeyAction.VIEW_INBOX, KeyAction.VIEW_UNREAD, KeyAction.VIEW_FAVORITES, KeyAction.VIEW_LOW_PRIORITY,
                KeyAction.VIEW_ARCHIVED, KeyAction.LOAD_OLDER),
                java.util.Arrays.stream(KeyAction.values()).filter(KeyAction::core).collect(java.util.stream.Collectors.toCollection(
                        () -> java.util.EnumSet.noneOf(KeyAction.class))));
    }
}
