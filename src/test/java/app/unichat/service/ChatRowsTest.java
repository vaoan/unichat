package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Set;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One row of the chat list as the core draws it for every window. */
class ChatRowsTest {
    private static final Instant NOW = Instant.parse("2030-03-04T12:30:00Z");

    private static ChatRows.Context context(List<Account> accounts, @org.jspecify.annotations.Nullable String accountChosen) {
        return new ChatRows.Context(accounts, accountChosen, true, null, NOW, ZoneOffset.UTC);
    }

    private static final ChatRows.Context PLAIN = new ChatRows.Context(List.of(), null, true, null, NOW, ZoneOffset.UTC);

    private static Chat ana() {
        Chat c = chat("!ana", Network.TELEGRAM, "Ana", NOW);
        c.setLastPreview("hola");
        return c;
    }

    @Test
    void aRowSaysYouOrTheSendersFirstName() {
        Chat mine = ana();
        app.unichat.model.Message sent = new app.unichat.model.Message("$1", "!ana", "@me", "Yo", true, NOW);
        sent.setBody("hola");
        mine.applyLastMessage(sent);
        assertEquals(I18n.t("chatRow.you") + "hola", ChatRows.chat(mine, PLAIN).preview());
        Chat group = ana();
        group.setGroup(true);
        group.setLastSenderName("Laura Gómez");
        assertEquals("Laura: hola", ChatRows.chat(group, PLAIN).preview());
        Chat direct = ana();
        direct.setLastSenderName("Ana");
        assertEquals("hola", ChatRows.chat(direct, PLAIN).preview(), "a direct chat needs no name");
        ChatList.Row row = ChatRows.chat(direct, PLAIN);
        assertEquals(Formats.listStamp(NOW, NOW, ZoneOffset.UTC), row.stamp());
        assertEquals(new ChatList.Picture(Formats.initials("Ana"), Formats.color("!ana"), null, Network.TELEGRAM), row.picture());
        assertEquals(RowTexts.chat(direct, null, NOW, ZoneOffset.UTC), row.a11y());
        ChatRows.Context noBadges = new ChatRows.Context(List.of(), null, false, "!ana", NOW, ZoneOffset.UTC);
        assertNull(ChatRows.chat(direct, noBadges).picture().network(), "network badges off");
        assertTrue(ChatRows.chat(direct, noBadges).current(), "the chat open");
    }

    @Test
    void theBadgeIsAMentionACountOrADot() {
        Chat read = ana();
        assertNull(ChatRows.chat(read, PLAIN).badge(), "nothing unread: no badge");
        Chat mentioned = ana();
        mentioned.setUnreadCount(3);
        mentioned.setMentionCount(1);
        assertEquals(new ChatList.Badge("@", false, false), ChatRows.chat(mentioned, PLAIN).badge());
        Chat many = ana();
        many.setUnreadCount(120);
        many.setMuted(true);
        assertEquals(new ChatList.Badge(Formats.badge(120), false, true), ChatRows.chat(many, PLAIN).badge());
        assertEquals(new ChatList.Marks(false, true, false), ChatRows.chat(many, PLAIN).marks());
        Chat marked = ana();
        marked.setMarkedUnread(true);
        assertEquals(new ChatList.Badge("", true, false), ChatRows.chat(marked, PLAIN).badge());
        assertTrue(ChatRows.chat(marked, PLAIN).unread());
    }

    @Test
    void theAccountTagOnlyWithTwoAccountsOrMoreAndNoAccountChosen() {
        Chat c = ana();
        c.setAccountId("a1");
        Account a1 = new Account("a1", Network.TELEGRAM, "Personal", AccountStatus.CONNECTED, null);
        Account a2 = new Account("a2", Network.TELEGRAM, "Trabajo", AccountStatus.CONNECTED, null);
        assertNull(ChatRows.chat(c, context(List.of(a1), null)).account(), "one account");
        ChatList.AccountTag tag = Objects.requireNonNull(ChatRows.chat(c, context(List.of(a1, a2), null)).account());
        assertEquals(new ChatList.AccountTag(Formats.accountShort("Personal"), I18n.t("chatRow.account", "Personal"), Formats.color("Personal")), tag);
        assertNull(ChatRows.chat(c, context(List.of(a1, a2), "a1")).account(), "an account chosen: every row is of it");
    }

    @Test
    void typingShowsWhoIsTyping() {
        Chat group = ana();
        group.setGroup(true);
        group.setTyping(Set.of("Luis"));
        ChatList.Row row = ChatRows.chat(group, PLAIN);
        assertTrue(row.typing());
        assertEquals(Formats.typing(Set.of("Luis")), row.preview());
        Chat direct = ana();
        direct.setTyping(Set.of("Ana"));
        assertEquals(I18n.t("chatRow.typing"), ChatRows.chat(direct, PLAIN).preview());
        assertFalse(ChatRows.chat(ana(), PLAIN).typing());
    }

    @Test
    void aFolderRowSaysItsNewestAndItsCounts() {
        Folder f = new Folder("f1", "Familia", List.of(), false);
        Chat newest = ana();
        ChatList.Row row = ChatRows.folder(f, 2, newest, 3, PLAIN);
        assertEquals("folder:f1", row.id());
        assertEquals(ChatList.Kind.FOLDER, row.kind());
        assertEquals("Ana: hola", row.preview());
        assertEquals(Formats.listStamp(NOW, NOW, ZoneOffset.UTC), row.stamp());
        assertEquals(new ChatList.Badge(Formats.badge(2), false, false), row.badge());
        assertEquals("Familia, " + I18n.n("folders.chatCount", 3) + ", " + I18n.n("rail.unread", 2) + ", Ana: hola", row.a11y());
        ChatList.Row empty = ChatRows.folder(f, 0, null, 0, PLAIN);
        assertEquals(I18n.t("folders.emptyRow"), empty.preview());
        assertEquals("", empty.stamp());
        assertNull(empty.badge());
        assertFalse(empty.unread());
    }
}
