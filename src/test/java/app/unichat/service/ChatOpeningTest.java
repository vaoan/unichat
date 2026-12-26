package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.service.ListedService.chat;
import static app.unichat.service.OpeningService.unread;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Opening from the list, and from outside it (a notice, a bring, a new chat's room), as the core does it for each window. */
class ChatOpeningTest {
    private final OpeningService svc = new OpeningService();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.fixed(Instant.parse("2030-03-04T12:30:00Z"), ZoneOffset.UTC));
    private final WindowState place = states.of("w");
    private final ChatList list = views.list("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();

    @BeforeEach
    void listen() {
        list.onChanged(() -> { });
        views.toasts().listen("w", t -> toasts.add(t.text()));
    }

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Chat server(String id, String title, String... channels) {
        Chat s = chat(id, Network.DISCORD, title, Instant.EPOCH);
        s.setSpace(true);
        s.setSpaceChildren(List.of(channels));
        return s;
    }

    @Test
    void aChatOpensAndIsRead() {
        Chat a = unread("!a", Network.TELEGRAM, "Ana");
        svc.put(a);
        list.open("!a");
        assertEquals("!a", place.place().chatId());
        assertFalse(a.isUnread(), "opened, it's read");
        assertEquals(View.INBOX, place.place().view());
    }

    @Test
    void anArchivedChatOpensInTheArchive() {
        Chat a = unread("!a", Network.TELEGRAM, "Ana");
        a.setArchived(true);
        svc.put(a);
        place.search("an");
        list.open("!a");
        assertEquals(View.INBOX, place.place().view(), "found by a search, it opens where the search is");
        place.search("");
        place.open(null);
        list.open("!a");
        assertEquals(View.ARCHIVED, place.place().view(), "from the inbox, in the archive");
        assertEquals("!a", place.place().chatId());
    }

    @Test
    void inAFolderAnArchivedChatOpensWhereItIs() {
        Chat a = unread("!a", Network.TELEGRAM, "Ana");
        a.setArchived(true);
        svc.put(a);
        String folder = svc.createFolder("Trabajo");
        svc.setInFolder(folder, a, true);
        place.openFolder(folder);
        list.open("!a");
        assertEquals(View.FOLDERS, place.place().view());
        assertEquals(folder, place.place().folderId());
        assertEquals("!a", place.place().chatId());
    }

    @Test
    void aChannelFromOutsideOpensInsideItsServer() {
        Chat general = unread("!general", Network.DISCORD, "#general");
        general.setArchived(true);
        svc.put(general, server("!srv", "Juegos", "!general"));
        list.openChat("!general");
        assertEquals("!srv", place.place().spaceId(), "inside its server, so it's clear where it came from");
        assertEquals(View.INBOX, place.place().view(), "and no switch to the archive");
        assertEquals("!general", place.place().chatId());
        assertFalse(general.isUnread());
    }

    @Test
    void aChatNotSyncedYetOpensWhenItArrives() {
        list.openChat("!new");
        assertEquals(List.of(I18n.t("main.openingChat")), toasts);
        assertNull(place.place().chatId(), "nothing to open yet");
        svc.put(unread("!new", Network.TELEGRAM, "Nuevo"));
        assertEquals("!new", place.place().chatId(), "it opens as it arrives");
        later.runDue(ChatOpening.WAIT_MS);
        assertEquals(List.of(I18n.t("main.openingChat")), toasts, "and nothing says it's slow after");
    }

    /** Review Focus 1: after 20 s it's said slow, and it never opens later by surprise. */
    @Test
    void aChatThatNeverArrivesIsSaidSlowAndNeverOpensLater() {
        svc.put(unread("!a", Network.TELEGRAM, "Ana"));
        list.open("!a");
        list.openChat("!late");
        later.runDue(ChatOpening.WAIT_MS - 1);
        assertEquals(List.of(I18n.t("main.openingChat")), toasts, "not yet");
        later.runDue(1);
        assertEquals(List.of(I18n.t("main.openingChat"), I18n.t("main.chatSlow")), toasts);
        svc.put(unread("!late", Network.TELEGRAM, "Tarde"));
        assertEquals("!a", place.place().chatId(), "arriving afterwards, it leaves the window as it was");
    }

    @Test
    void aNewerOpenTakesThePlaceOfOneWaiting() {
        svc.put(unread("!a", Network.TELEGRAM, "Ana"));
        list.openChat("!late");
        list.open("!a");
        svc.put(unread("!late", Network.TELEGRAM, "Tarde"));
        assertEquals("!a", place.place().chatId(), "the person moved on: the one waiting is dropped");
        later.runAll();
        assertEquals(List.of(I18n.t("main.openingChat")), toasts, "and never said slow");
    }

    @Test
    void aServerRowOpensItsChannelsAndAsksThemOnce() {
        svc.put(chat("!general", Network.DISCORD, "#general", Instant.EPOCH), server("!srv", "Juegos", "!general"));
        list.open("!srv");
        assertEquals("!srv", place.place().spaceId());
        list.view();
        list.choose("back");
        list.open("!srv");
        list.view();
        assertEquals(List.of("loadAll !srv"), svc.calls("loadAll"), "all its channels asked once");
        assertEquals(List.of("names !srv"), svc.calls("names"), "and their names once");
        assertNull(place.place().chatId(), "a server isn't a chat open");
    }

    @Test
    void aChannelToJoinOpensOnceTheBridgeHasIt() {
        svc.names("!srv", java.util.Map.of("!news", "#news"));
        svc.put(server("!srv", "Juegos", "!news"));
        place.openSpace("!srv");
        assertEquals(ChatList.Kind.UNJOINED, list.view().rows().getFirst().kind());
        list.open("!news");
        assertEquals(List.of("join !news"), svc.calls("join"));
        assertEquals(List.of(I18n.t("spaces.joining", "#news")), toasts);
        list.open("!news");
        assertEquals(1, svc.calls("join").size(), "one join at a time");
        svc.joinAsked(0).complete(null);
        assertNull(place.place().chatId(), "joined, but the bridge hasn't brought it yet");
        svc.put(chat("!news", Network.DISCORD, "#news", Instant.EPOCH));
        assertEquals("!news", place.place().chatId(), "it opens once the bridge has it");
    }

    @Test
    void aChannelThatTakesLongerThanThirtySecondsIsOnlySaid() {
        svc.names("!srv", java.util.Map.of("!news", "#news"));
        svc.put(server("!srv", "Juegos", "!news"));
        place.openSpace("!srv");
        list.view();
        list.open("!news");
        svc.joinAsked(0).complete(null);
        later.runDue(SpaceJoins.WAIT_MS);
        assertEquals(List.of(I18n.t("spaces.joining", "#news"), I18n.t("spaces.joined", "#news")), toasts);
        svc.put(chat("!news", Network.DISCORD, "#news", Instant.EPOCH));
        assertNull(place.place().chatId(), "it shows up in the list, never opened by surprise");
    }

    @Test
    void aJoinRefusedIsSaid() {
        svc.names("!srv", java.util.Map.of("!news", "#news"));
        svc.put(server("!srv", "Juegos", "!news"));
        place.openSpace("!srv");
        list.view();
        list.open("!news");
        svc.joinAsked(0).completeExceptionally(new IllegalStateException("no"));
        assertEquals(I18n.t("spaces.joinFailed", "#news"), toasts.getLast());
        list.open("!news");
        assertEquals(2, svc.calls("join").size(), "a join refused can be asked again");
    }

    @Test
    void anOfferIsAddedWithItsToasts() {
        svc.offer(Network.DISCORD, new ChatService.GroupOffer("g1", "Juegos"), new ChatService.GroupOffer("g2", "Música"));
        list.view();
        list.open("offer:g1");
        list.open("offer:g2");
        assertEquals(List.of("add g1", "add g2"), svc.calls("add"));
        svc.addAsked(0).complete(null);
        svc.addAsked(1).completeExceptionally(new IllegalStateException("no"));
        assertEquals(List.of(I18n.t("spaces.adding", "Juegos"), I18n.t("spaces.adding", "Música"), I18n.t("spaces.alreadyIn", "Juegos"),
                I18n.t("spaces.addFailed", "Música")), toasts);
    }

    @Test
    void aFolderRowOpensTheFolder() {
        String folder = svc.createFolder("Trabajo");
        place.show(View.FOLDERS);
        list.open("folder:" + folder);
        assertEquals(folder, place.place().folderId());
    }

    @Test
    void anIdThatIsNothingOpensNothing() {
        WindowState.Place before = place.place();
        list.open("!nothing");
        list.open("offer:nothing");
        assertEquals(before, place.place());
        assertEquals(List.of(), svc.calls("join"));
    }

    @Test
    void eachWindowWaitsForItsOwn() {
        WindowState other = states.of("x");
        ChatList otherList = views.list("x");
        otherList.onChanged(() -> { });
        list.openChat("!new");
        otherList.openChat("!other");
        svc.put(unread("!new", Network.TELEGRAM, "Nuevo"), unread("!other", Network.TELEGRAM, "Otro"));
        assertEquals("!new", place.place().chatId());
        assertEquals("!other", other.place().chatId());
    }

    /** Review: the chat already open, opened again from the list (marked unread meanwhile), is read again. */
    @Test
    void theChatOpenOpenedAgainIsReadAgain() {
        Chat a = unread("!a", Network.TELEGRAM, "Ana");
        svc.put(a);
        list.open("!a");
        a.setUnreadCount(1);
        list.open("!a");
        assertFalse(a.isUnread());
        assertEquals(List.of("read !a", "read !a"), svc.calls("read"));
    }

    /** Review: a folder opened is the person moving on, and what was waited for never opens after it. */
    @Test
    void aFolderOpenedDropsTheChatWaited() {
        String folder = svc.createFolder("Trabajo");
        place.show(View.FOLDERS);
        list.openChat("!late");
        list.open("folder:" + folder);
        svc.put(unread("!late", Network.TELEGRAM, "Tarde"));
        assertNull(place.place().chatId());
        assertEquals(folder, place.place().folderId());
    }

    /**
     * Review: an open asked while an older one arrives is the one that stays waiting, and opens when it comes: asked as the
     * arrival of !x is looked up (before it's taken out of the waits), and as it's shown (after).
     */
    @Test
    void anOpenAskedWhileAnotherArrivesStaysAndOpensLast() {
        list.openChat("!x");
        svc.put(unread("!w", Network.TELEGRAM, "Uve")); // !x isn't here: arrivals look it up and find nothing
        svc.whenChatLooked("!x", () -> list.openChat("!y"));
        svc.put(unread("!x", Network.TELEGRAM, "Equis"));
        assertNull(place.place().chatId(), "the older open, replaced as it arrived, opens nothing");
        svc.put(unread("!y", Network.TELEGRAM, "Ye"));
        assertEquals("!y", place.place().chatId(), "the newer open wins");
        list.openChat("!v");
        svc.whenChatsAsked(() -> list.openChat("!z")); // asked as the arrival of !v shows it
        svc.put(unread("!v", Network.TELEGRAM, "Ve"));
        svc.put(unread("!z", Network.TELEGRAM, "Zeta"));
        assertEquals("!z", place.place().chatId(), "the newer open wins here too");
    }

    /** Review: whoever hears "opening" may end the wait at once (a test's timers): the wait is there before it's said. */
    @Test
    void theWaitIsThereBeforeItsSaid() {
        views.toasts().listen("w", t -> {
            toasts.add(t.text());
            if (t.text().equals(I18n.t("main.openingChat")) || t.text().startsWith(I18n.t("spaces.joining", "#news"))) later.runAll();
        });
        list.openChat("!late");
        assertEquals(I18n.t("main.chatSlow"), toasts.getLast());
        svc.names("!srv", java.util.Map.of("!news", "#news"));
        svc.put(server("!srv", "Juegos", "!news"));
        place.openSpace("!srv");
        list.view();
        list.open("!news");
        assertEquals(I18n.t("spaces.joined", "#news"), toasts.getLast());
    }

    /** Review: a session ending drops what its windows waited for and lets the session's listeners go. */
    @Test
    void aSessionEndingDropsWhatWasWaitedAndListensToNothing() {
        int before = svc.listening();
        list.openChat("!late");
        assertTrue(svc.listening() > before);
        WindowViews.forget(svc);
        assertEquals(0, svc.listening(), "neither opening, reading, the archive nor the list hear the session");
        assertEquals(0, later.pending(), "and no wait of theirs is left to run");
        svc.put(unread("!late", Network.TELEGRAM, "Tarde"));
        assertNull(place.place().chatId());
        later.runAll();
        assertEquals(List.of(I18n.t("main.openingChat")), toasts, "and nothing is said slow after");
    }

    /** Review: a window still holding its list after the session ended (its page not told yet) opens nothing more through it. */
    @Test
    void anOpenAskedAfterTheSessionEndedWaitsForNothing() {
        WindowViews.forget(svc);
        list.openChat("!late");
        assertEquals(0, svc.listening(), "the ended session isn't heard again");
        assertEquals(0, later.pending(), "nor waited on");
    }

    @Test
    void theRecentPicturesLeaveBridgeBotsOutAndAreAtMostAHundredAndFifty() {
        for (int i = 0; i < ChatLists.PICTURES_READY + 5; i++) {
            Chat c = chat("!c" + i, Network.TELEGRAM, "C" + i, Instant.parse("2030-03-04T12:00:00Z").plusSeconds(i));
            c.setAvatarUrl("mxc://s/" + i);
            svc.put(c);
        }
        for (int i = 0; i < 5; i++) svc.put(chat("!none" + i, Network.TELEGRAM, "N" + i, Instant.parse("2030-03-06T12:00:00Z").plusSeconds(i)));
        Chat bot = chat("!bot", Network.TELEGRAM, "Bot", Instant.parse("2030-03-05T12:00:00Z"));
        bot.setAvatarUrl("mxc://s/bot");
        bot.setBridgeBot(true);
        svc.put(bot);
        List<String> ready = list.recentPictures();
        assertEquals(ChatLists.PICTURES_READY, ready.size(), "the newest chats without a picture take no place");
        assertFalse(ready.contains("mxc://s/bot"));
        assertEquals("mxc://s/" + (ChatLists.PICTURES_READY + 4), ready.getFirst(), "the newest first");
    }

    @Test
    void theRecentChatsPicturesAreTheCoresToKeepReady() {
        Chat a = chat("!a", Network.TELEGRAM, "Ana", Instant.parse("2030-03-04T12:00:00Z"));
        a.setAvatarUrl("mxc://s/a");
        Chat b = chat("!b", Network.TELEGRAM, "Beto", Instant.parse("2030-03-04T12:10:00Z"));
        b.setAvatarUrl("mxc://s/b");
        Chat none = chat("!c", Network.TELEGRAM, "Carla", Instant.parse("2030-03-04T12:20:00Z"));
        svc.put(a, b, none);
        assertEquals(List.of("mxc://s/b", "mxc://s/a"), list.recentPictures(), "newest first, only those with a picture");
    }

    /** A folder id that names no folder opens nothing: a made-up one never reaches the window's place. */
    @Test
    void aFolderThatIsntThereOpensNothing() {
        place.show(View.FOLDERS);
        WindowState.Place before = place.place();
        list.open("folder:made-up");
        assertEquals(before, place.place());
    }

    /** A wait that ended as its chat arrived leaves no timer: its "slow" isn't kept waiting for 20 s for nothing. */
    @Test
    void aChatArrivedLeavesNoTimerBehind() {
        list.openChat("!new");
        svc.put(unread("!new", Network.TELEGRAM, "Nuevo"));
        assertEquals("!new", place.place().chatId());
        later.runDue(ListChanges.GAP_MS); // the list told of the chat
        assertEquals(0, later.pending(), "nothing waits once the chat came");
    }
}
