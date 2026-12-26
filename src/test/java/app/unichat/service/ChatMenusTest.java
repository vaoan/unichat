package app.unichat.service;

import app.unichat.Present;
import app.unichat.api.ChatList;
import app.unichat.api.MenuItem;
import app.unichat.api.MenuItem.Check;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A row's menu and the list's own, as the core offers them to every window, and what choosing an item does. */
class ChatMenusTest {
    private static final ZoneId MADRID = ZoneId.of("Europe/Madrid");
    /** Tuesday 22 December 2026, 15:00 in Madrid. */
    private static final Instant NOW = ZonedDateTime.of(2026, 12, 22, 15, 0, 0, 0, MADRID).toInstant();

    /** Records what the menus ask of it that a test checks wasn't asked. */
    private static final class MenuService extends ListedService {
        final List<String> calls = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<Void> setFavorite(String id, boolean v) {
            calls.add("favorite " + id + " " + v);
            return super.setFavorite(id, v);
        }

        @Override public CompletableFuture<Void> setReminder(String id, @Nullable Instant at) {
            calls.add("remind " + id + " " + at);
            return super.setReminder(id, at);
        }

        /** Every time the chats are read: what drawing the list costs. */
        final AtomicInteger listed = new AtomicInteger();

        @Override public List<Chat> chats() {
            listed.incrementAndGet();
            return super.chats();
        }
    }

    private final MenuService svc = new MenuService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.fixed(NOW, MADRID));
    private final WindowState place = states.of("w");
    private final ChatList list = views.list("w");

    @AfterEach
    void stop() {
        WindowViews.forget(svc);
        svc.stop();
    }

    private static Chat group(String id, String title) {
        Chat c = chat(id, Network.TELEGRAM, title, NOW.minusSeconds(60));
        c.setGroup(true);
        c.setPrefKey("telegram:" + id);
        return c;
    }

    private static Chat server(String id, String title) {
        Chat s = chat(id, Network.DISCORD, title, NOW.minusSeconds(60));
        s.setSpace(true);
        s.setPrefKey("discord:" + id);
        return s;
    }

    private static List<String> labels(List<MenuItem> items) {
        return items.stream().map(i -> (i.separatorBefore() ? "| " : "") + i.label() + (i.items().isEmpty() ? "" : " ▸")).toList();
    }

    private static MenuItem item(List<MenuItem> items, String id) {
        for (MenuItem i : items) {
            if (i.id().equals(id)) return i;
            for (MenuItem inside : i.items()) if (inside.id().equals(id)) return inside;
        }
        throw new AssertionError("no item " + id + " in " + items);
    }

    private static boolean has(List<MenuItem> items, String id) {
        return items.stream().anyMatch(i -> i.id().equals(id) || has(i.items(), id));
    }

    private static Throwable refusal(CompletableFuture<Void> f) {
        ExecutionException e = assertThrows(ExecutionException.class, f::get);
        return Present.of(e.getCause());
    }

    @Test
    void aChatsMenuIsInItsOrder() throws Exception {
        Chat g = group("!g", "Familia");
        g.setUnreadCount(2);
        Chat d = chat("!d", Network.TELEGRAM, "Ana", NOW.minusSeconds(30));
        d.setPrefKey("telegram:!d");
        svc.put(g, d);
        List<MenuItem> menu = list.menu("!g");
        assertEquals(List.of(I18n.t("chatMenu.markRead"), I18n.t("chatMenu.favorite"), I18n.t("chatMenu.pin"), I18n.t("chatMenu.mute"),
                I18n.t("chatMenu.remind") + " ▸", "| " + I18n.t("chatMenu.toLowPriority"), I18n.t("chatMenu.archive"),
                I18n.t("chatMenu.folders") + " ▸", "| " + I18n.t("chatMenu.leaveGroup")), labels(menu));
        assertTrue(menu.getLast().danger(), "leaving is the dangerous one");
        assertEquals(List.of("read", "favorite", "pin", "mute", "remind", "lowPriority", "archive", "folders", "leave"),
                menu.stream().map(MenuItem::id).toList());
        assertEquals(I18n.t("chatMenu.deleteChat"), list.menu("!d").getLast().label(), "a direct chat is deleted, not left");
        assertEquals(I18n.t("chatMenu.markUnread"), list.menu("!d").getFirst().label());
        list.act("!g", "read", "").get();
        assertFalse(g.isUnread());
        list.act("!d", "favorite", "").get();
        assertEquals(I18n.t("chatMenu.unfavorite"), item(list.menu("!d"), "unfavorite").label(), "the item says what it would do now");
        list.act("!d", "archive", "").get();
        assertTrue(d.archived());
        assertEquals(List.of(), list.menu("offer:x"), "a row that isn't a chat has no menu");
    }

    @Test
    void theReminderTimesAreTheCoresClock() throws Exception {
        Chat g = group("!g", "Familia");
        svc.put(g);
        assertFalse(has(list.menu("!g"), "remind:clear"), "nothing to clear");
        list.act("!g", "remind:1h", "").get();
        assertEquals(ZonedDateTime.of(2026, 12, 22, 16, 0, 0, 0, MADRID).toInstant(), g.reminderAt());
        list.act("!g", "remind:3h", "").get();
        assertEquals(ZonedDateTime.of(2026, 12, 22, 18, 0, 0, 0, MADRID).toInstant(), g.reminderAt());
        list.act("!g", "remind:tomorrow", "").get();
        Instant tomorrow = ZonedDateTime.of(2026, 12, 23, 9, 0, 0, 0, MADRID).toInstant();
        assertEquals(tomorrow, g.reminderAt());
        MenuItem clear = item(list.menu("!g"), "remind:clear");
        assertEquals(I18n.t("chatMenu.clearReminder", Formats.listStamp(tomorrow, NOW, MADRID)), clear.label());
        assertTrue(clear.separatorBefore());
        list.act("!g", "remind:monday", "").get();
        assertEquals(ZonedDateTime.of(2026, 12, 28, 9, 0, 0, 0, MADRID).toInstant(), g.reminderAt());
        list.act("!g", "remind:clear", "").get();
        assertNull(g.reminderAt());
    }

    @Test
    void aServersMenuHasNoReadNorLeave() {
        svc.put(server("!s", "Juegos"));
        List<MenuItem> menu = list.menu("!s");
        assertEquals(List.of("favorite", "pin", "mute", "archive", "folders"), menu.stream().map(MenuItem::id).toList());
        assertTrue(item(menu, "archive").separatorBefore());
    }

    @Test
    void aFolderTickPutsTheChatInAndOut() throws Exception {
        Chat g = group("!g", "Familia");
        Chat bot = group("!bot", "Telegram bridge bot");
        bot.setBridgeBot(true);
        svc.put(g, bot);
        String work = svc.createFolder("Trabajo");
        MenuItem tick = item(list.menu("!g"), "folder:" + work);
        assertEquals(Check.OFF, tick.check());
        assertEquals("Trabajo", tick.label());
        assertTrue(item(list.menu("!g"), "newFolder").separatorBefore(), "a new folder after the ticks");
        list.act("!g", "folder:" + work, "").get();
        assertTrue(Present.of(svc.folders().getFirst()).chatKeys().contains("telegram:!g"));
        MenuItem ticked = item(list.menu("!g"), "unfolder:" + work);
        assertEquals(Check.ON, ticked.check());
        list.act("!g", "unfolder:" + work, "").get();
        assertFalse(svc.folders().getFirst().chatKeys().contains("telegram:!g"));
        assertFalse(has(list.menu("!bot"), "folders"), "a bridge bot is in no folder");
        Chat personal = server("!me", "Yo");
        personal.setPersonalSpace(true);
        Chat invited = group("!inv", "Invitación");
        invited.setInvite(true);
        svc.put(personal, invited);
        assertFalse(has(list.menu("!me"), "folders"), "nor the personal space");
        assertFalse(has(list.menu("!inv"), "folders"), "nor an invitation");
    }

    @Test
    void newFolderAsksItsNameAndABlankNameSaysWhy() throws Exception {
        Chat g = group("!g", "Familia");
        svc.put(g);
        MenuItem make = item(list.menu("!g"), "newFolder");
        MenuItem.Ask ask = Present.of(make.ask());
        assertEquals(I18n.t("folders.dialog.name"), ask.field());
        assertEquals("", ask.initial());
        assertEquals(I18n.t("folders.dialog.create"), ask.confirm());
        assertFalse(ask.danger());
        Throwable blank = refusal(list.act("!g", "newFolder", "  "));
        assertInstanceOf(IllegalArgumentException.class, blank);
        assertEquals(I18n.t("folders.dialog.nameNeeded"), blank.getMessage());
        assertEquals(List.of(), svc.folders(), "nothing made");
        list.act("!g", "newFolder", "Casa").get();
        Folder made = svc.folders().getFirst();
        assertEquals("Casa", made.name());
        assertTrue(made.chatKeys().contains("telegram:!g"), "the new folder starts with the chat");
        place.show(View.FOLDERS);
        MenuItem among = item(list.menu("header"), "newFolder");
        assertNotNullAsk(among);
        list.act("header", "newFolder", "Viajes").get();
        assertEquals(List.of("Casa", "Viajes"), svc.folders().stream().map(Folder::name).toList());
    }

    private static void assertNotNullAsk(MenuItem i) {
        assertEquals(I18n.t("folders.dialog.name"), Present.of(i.ask()).field());
    }

    @Test
    void insideAFolderARowCanLeaveIt() throws Exception {
        Chat g = group("!g", "Familia");
        svc.put(g);
        String work = svc.createFolder("Trabajo");
        svc.setInFolder(work, g, true);
        assertFalse(has(list.menu("!g"), "removeFromFolder"), "outside a folder");
        place.openFolder(work);
        List<MenuItem> menu = list.menu("!g");
        assertEquals("removeFromFolder", menu.get(menu.indexOf(item(menu, "folders")) + 1).id(), "right after the folders");
        list.act("!g", "removeFromFolder", "").get();
        assertFalse(svc.folders().getFirst().chatKeys().contains("telegram:!g"));
        assertFalse(has(list.menu("!g"), "removeFromFolder"), "no longer in it");
    }

    @Test
    void aFolderRowRenamesFavoritesAndDeletesAfterAsking() throws Exception {
        String work = svc.createFolder("Trabajo");
        String row = "folder:" + work;
        List<MenuItem> menu = list.menu(row);
        assertEquals(List.of("rename", "folderFavorite", "delete"), menu.stream().map(MenuItem::id).toList());
        assertEquals("Trabajo", Present.of(item(menu, "rename").ask()).initial());
        MenuItem delete = item(menu, "delete");
        MenuItem.Ask ask = Present.of(delete.ask());
        assertEquals(I18n.t("folders.dialog.confirmDelete", "Trabajo"), ask.question());
        assertNull(ask.field(), "a plain yes or no");
        assertTrue(ask.danger());
        assertTrue(delete.danger());
        assertTrue(delete.separatorBefore());
        list.act(row, "rename", "Oficina").get();
        assertEquals("Oficina", svc.folders().getFirst().name());
        assertEquals(I18n.t("folders.dialog.nameNeeded"), refusal(list.act(row, "rename", "")).getMessage());
        list.act(row, "folderFavorite", "").get();
        assertTrue(svc.folders().getFirst().favorite());
        assertEquals(I18n.t("folders.unfavorite"), item(list.menu(row), "folderUnfavorite").label());
        list.act(row, "delete", "").get();
        assertEquals(List.of(), svc.folders());
        assertEquals(List.of(), list.menu(row), "a folder gone has no menu");
    }

    /** Review Focus 3: a menu drawn, then the chat changed before the click. */
    @Test
    void anItemNoLongerOfferedIsRefused() throws Exception {
        Chat g = group("!g", "Familia");
        svc.put(g);
        assertTrue(has(list.menu("!g"), "favorite"), "drawn with favorite");
        g.setFavorite(true); // favorited elsewhere
        svc.told();
        Throwable gone = refusal(list.act("!g", "favorite", ""));
        assertInstanceOf(IllegalStateException.class, gone);
        assertEquals(I18n.t("menu.gone"), gone.getMessage());
        assertEquals(List.of(), svc.calls, "nothing toggled back");
        String work = svc.createFolder("Trabajo");
        svc.deleteFolder(work);
        assertEquals(I18n.t("menu.gone"), refusal(list.act("!g", "folder:" + work, "")).getMessage(), "a folder deleted meanwhile");
        assertEquals(I18n.t("menu.gone"), refusal(list.act("!g", "remind:clear", "")).getMessage(), "no reminder to clear");
        assertEquals(I18n.t("menu.gone"), refusal(list.act("!g", "remind", "")).getMessage(), "a submenu itself does nothing");
        svc.leaveChat("!g").get();
        assertEquals(I18n.t("menu.gone"), refusal(list.act("!g", "unfavorite", "")).getMessage(), "the chat left");
        assertEquals(List.of(), svc.calls);
    }

    @Test
    void theListsOwnMenuIsAnsweredWithoutDrawingTheListOutsideAServer() {
        svc.listed.set(0);
        assertEquals(List.of(), list.menu(ChatList.HEADER), "the inbox offers nothing of its own");
        place.show(View.FOLDERS);
        assertEquals(List.of("newFolder"), list.menu(ChatList.HEADER).stream().map(MenuItem::id).toList());
        assertEquals(0, svc.listed.get(), "nor reads every chat to say so");
    }

    @Test
    void markAllReadReadsEveryChannelOfTheServer() throws Exception {
        Chat s = server("!s", "Juegos");
        s.setSpaceChildren(List.of("!a", "!b"));
        Chat a = chat("!a", Network.DISCORD, "#general", NOW.minusSeconds(10));
        a.setUnreadCount(3);
        a.setSpaceParents(java.util.Set.of("!s"));
        Chat b = chat("!b", Network.DISCORD, "#memes", NOW.minusSeconds(20));
        b.setUnreadCount(1);
        b.setSpaceParents(java.util.Set.of("!s"));
        Chat other = chat("!o", Network.TELEGRAM, "Otro", NOW.minusSeconds(5));
        other.setUnreadCount(1);
        svc.put(s, a, b, other);
        assertEquals(List.of(), list.menu("header"), "the inbox has no actions of its own");
        place.openSpace("!s");
        MenuItem mark = item(list.menu("header"), "markAllRead");
        assertTrue(mark.enabled());
        assertEquals(List.of(mark), Present.of(list.view().header()).actions(), "the header carries them");
        list.act("header", "markAllRead", "").get();
        assertFalse(a.isUnread());
        assertFalse(b.isUnread());
        assertTrue(other.isUnread(), "only the server's");
        assertFalse(item(list.menu("header"), "markAllRead").enabled(), "nothing left unread");
        assertEquals(I18n.t("menu.gone"), refusal(list.act("header", "markAllRead", "")).getMessage(), "disabled is refused");
    }

    /** Review Focus 5: a menu shortens a name, which stays text. */
    @Test
    void aLongFolderNameIsShortenedInTheMenu() {
        svc.put(group("!g", "Familia"));
        String name = "<img src=x onerror=alert(1)>" + "a".repeat(13);
        assertEquals(41, name.length());
        svc.createFolder(name);
        MenuItem tick = list.menu("!g").stream().filter(i -> i.id().equals("folders")).findFirst().orElseThrow().items().getFirst();
        assertEquals(name.substring(0, 40) + "…", tick.label());
        svc.createFolder("a_b");
        assertTrue(labels(item(list.menu("!g"), "folders").items()).contains("a_b"), "kept as written");
    }

    /** A long name is cut between whole characters: an emoji where the cut falls never loses half of itself. */
    @Test
    void aLongNameIsCutNeverThroughAnEmoji() {
        String name = "a".repeat(ChatMenus.NAME_MAX - 1) + "\uD83D\uDE00 and more";
        assertEquals("a".repeat(ChatMenus.NAME_MAX - 1) + "…", ChatMenus.shortName(name), "the emoji goes whole");
    }
}
