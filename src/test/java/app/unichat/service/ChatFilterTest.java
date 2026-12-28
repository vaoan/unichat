package app.unichat.service;

import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ChatFilterTest {
    private static Chat chat(String id, Network n, long t) {
        Chat c = new Chat(id);
        c.setTitle(id);
        c.setNetwork(n);
        c.setLastActivity(Instant.ofEpochSecond(t));
        return c;
    }

    private static List<String> ids(List<Chat> chats) {
        return chats.stream().map(Chat::id).toList();
    }

    @Test
    void inboxHidesArchivedLowPriorityAndBridgeBotsAndSortsPinnedThenRecent() {
        Chat a = chat("a", Network.WHATSAPP, 10);
        Chat b = chat("b", Network.TELEGRAM, 30);
        Chat pinned = chat("pinned", Network.SIGNAL, 1);
        pinned.setPinned(true);
        Chat archived = chat("archived", Network.WHATSAPP, 50);
        archived.setArchived(true);
        Chat low = chat("low", Network.WHATSAPP, 40);
        low.setLowPriority(true);
        Chat bot = chat("bot", Network.WHATSAPP, 60);
        bot.setBridgeBot(true);
        List<Chat> all = List.of(a, b, pinned, archived, low, bot);

        assertEquals(List.of("pinned", "b", "a"), ids(ChatFilter.DEFAULT.apply(all)));
        assertEquals(List.of("archived"), ids(ChatFilter.of(Place.START.withView(View.ARCHIVED)).apply(all)));
        assertEquals(List.of("low"), ids(ChatFilter.of(Place.START.withView(View.LOW_PRIORITY)).apply(all)));
    }

    @Test
    void networkAndUnreadFilters() {
        Chat a = chat("a", Network.WHATSAPP, 10);
        a.setUnreadCount(2);
        Chat b = chat("b", Network.WHATSAPP, 20);
        Chat c = chat("c", Network.TELEGRAM, 30);
        c.setMarkedUnread(true);
        List<Chat> all = List.of(a, b, c);
        assertEquals(List.of("b", "a"), ids(ChatFilter.of(Place.START.withNetwork(Network.WHATSAPP, null)).apply(all)));
        assertEquals(List.of("c", "a"), ids(ChatFilter.of(Place.START.withView(View.UNREAD)).apply(all)));
    }

    @Test
    void accountFilterKeepsOnlyThatLogin() {
        Chat personal = chat("p", Network.WHATSAPP, 10);
        personal.setAccountId("whatsapp:1");
        Chat work = chat("w", Network.WHATSAPP, 20);
        work.setAccountId("whatsapp:2");
        Chat tg = chat("t", Network.TELEGRAM, 30);
        List<Chat> all = List.of(personal, work, tg);
        assertEquals(List.of("w"), ids(ChatFilter.of(Place.START.withNetwork(Network.WHATSAPP, "whatsapp:2")).apply(all)));
        assertEquals(List.of("w", "p"), ids(ChatFilter.of(Place.START.withNetwork(Network.WHATSAPP, null)).apply(all)),
                "the network with no account shows every account");
    }

    @Test
    void searchIsAccentInsensitiveIncludesArchivedAndMembers() {
        Chat mama = chat("Mamá", Network.WHATSAPP, 10);
        mama.setArchived(true);
        Chat grupo = chat("Grupo", Network.TELEGRAM, 20);
        grupo.setMembers(List.of(new Member("@x", "José Pérez", null)));
        List<Chat> all = List.of(mama, grupo);
        assertEquals(List.of("Mamá"), ids(ChatFilter.of(Place.START.withSearch("mama")).apply(all)));
        assertEquals(List.of("Grupo"), ids(ChatFilter.of(Place.START.withSearch("jose")).apply(all)));
    }

    @Test
    void inboxBadgeCountMatchesNoLeidosFilterForEveryFlagMix() {
        // The bug: badge said "1" but "No leídos" was empty. Badge and the filter must count the same chats.
        Chat plain = chat("plain", Network.WHATSAPP, 10);
        plain.setUnreadCount(1);
        Chat low = chat("low", Network.WHATSAPP, 20);
        low.setUnreadCount(1);
        low.setLowPriority(true);
        Chat muted = chat("muted", Network.WHATSAPP, 30);
        muted.setUnreadCount(1);
        muted.setMuted(true);
        Chat archived = chat("archived", Network.WHATSAPP, 40);
        archived.setUnreadCount(1);
        archived.setArchived(true);
        Chat marked = chat("marked", Network.TELEGRAM, 50);
        marked.setMarkedUnread(true);
        Chat read = chat("read", Network.WHATSAPP, 60);
        List<Chat> all = List.of(plain, low, muted, archived, marked, read);

        long badge = all.stream().filter(UnreadCount::inboxUnread).count();
        List<String> noLeidos = ids(ChatFilter.of(Place.START.withView(View.UNREAD)).apply(all));
        assertEquals(badge, noLeidos.size(), "badge count must equal the No leídos list size");
        assertEquals(List.of("marked", "plain"), noLeidos, "plain + marked-unread; low/muted/archived excluded");
    }

    @Test
    void inboxUnreadExcludesLowPriorityMutedArchivedAndBots() {
        Chat low = chat("low", Network.WHATSAPP, 10);
        low.setUnreadCount(1);
        low.setLowPriority(true);
        Chat muted = chat("muted", Network.WHATSAPP, 10);
        muted.setUnreadCount(1);
        muted.setMuted(true);
        Chat bot = chat("bot", Network.WHATSAPP, 10);
        bot.setUnreadCount(1);
        bot.setBridgeBot(true);
        Chat ok = chat("ok", Network.WHATSAPP, 10);
        ok.setUnreadCount(1);
        assertFalse(UnreadCount.inboxUnread(low));
        assertFalse(UnreadCount.inboxUnread(muted));
        assertFalse(UnreadCount.inboxUnread(bot));
        assertTrue(UnreadCount.inboxUnread(ok));
    }

    /**
     * The query is folded once, when the filter is made, never again for each chat or member: over a list of many chats
     * with members, the query goes through the folding one time.
     */
    @Test
    void theQueryIsFoldedOnceForTheWholeList() {
        List<Chat> all = new java.util.ArrayList<>();
        for (int i = 0; i < 50; i++) {
            Chat c = chat("Chat " + i, Network.WHATSAPP, i);
            c.setMembers(List.of(new Member("@x" + i, "Pérez " + i, null), new Member("@y" + i, "Gómez " + i, null)));
            all.add(c);
        }
        Chat mama = chat("Mamá", Network.WHATSAPP, 100);
        all.add(mama);
        List<String> folded = new java.util.ArrayList<>();
        ChatFilter f = new ChatFilter(ChatFilter.View.INBOX, null, null, false, "MAMÁ", s -> {
            folded.add(s);
            return app.unichat.support.Folding.fold(s);
        });
        assertEquals(List.of("Mamá"), ids(f.apply(all)));
        assertEquals(1, java.util.Collections.frequency(folded, "MAMÁ"), "the query, once for the whole list");
        assertEquals(List.of("Mamá"), ids(ChatFilter.of(Place.START.withSearch("MAMÁ")).apply(all)), "the core's own folding");
    }

    /** Each list's rule, written once ({@code View.shows}), the inbox's servers and favorites read it too. */
    @Test
    void eachListsRule() {
        Chat c = chat("c", Network.WHATSAPP, 1);
        c.setFavorite(true);
        c.setLowPriority(true);
        assertFalse(ChatFilter.View.INBOX.shows(c));
        assertTrue(ChatFilter.View.LOW_PRIORITY.shows(c));
        assertTrue(ChatFilter.View.FAVORITES.shows(c));
        assertFalse(ChatFilter.View.ARCHIVE.shows(c));
        c.setArchived(true);
        assertTrue(ChatFilter.View.ARCHIVE.shows(c));
        assertFalse(ChatFilter.View.FAVORITES.shows(c), "an archived favorite is in the archive");
        assertFalse(ChatFilter.View.LOW_PRIORITY.shows(c));
    }

    @Test
    void spacesNeverShowInAnyView() {
        Chat s = chat("!s", Network.DISCORD, 100);
        s.setTitle("Servidor Unichat");
        s.setSpace(true);
        s.setUnreadCount(3);
        s.setFavorite(true);
        for (ChatFilter f : List.of(ChatFilter.DEFAULT, ChatFilter.of(Place.START.withView(View.FAVORITES)),
                ChatFilter.of(Place.START.withView(View.ARCHIVED)), ChatFilter.of(Place.START.withSearch("servidor")))) {
            assertFalse(f.matches(s), f.toString());
        }
    }

    @Test
    void spacesNeverCountAsUnread() {
        Chat s = chat("!s", Network.DISCORD, 100);
        s.setSpace(true);
        s.setUnreadCount(3);
        assertFalse(UnreadCount.inboxUnread(s));
    }

    /** A window's place is its filter: the core's lists read as the inbox, unread or the archive, over its network and search. */
    @Test
    void aPlaceIsItsFilter() {
        Place unread = Place.START
                .withView(View.UNREAD).withNetwork(Network.TELEGRAM, "a2").withSearch("q");
        assertEquals(new ChatFilter(ChatFilter.View.INBOX, Network.TELEGRAM, "a2", true, "q"), ChatFilter.of(unread));
        assertEquals(ChatFilter.View.ARCHIVE, ChatFilter.of(Place.START
                .withView(View.ARCHIVED)).view());
        assertEquals(ChatFilter.DEFAULT, ChatFilter.of(Place.START
                .withView(View.FOLDERS)), "the folders cover an unfiltered inbox");
        for (View v : View.values()) {
            if (v != View.FOLDERS) {
                assertEquals(v, ChatFilter.of(Place.START.withView(v)).listView(), "both ways: " + v);
            }
        }
    }
}
