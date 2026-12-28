package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.Header;
import app.unichat.api.ChatList.Kind;
import app.unichat.api.ChatList.Row;
import app.unichat.api.MenuItem;
import app.unichat.api.MenuItem.Ask;
import app.unichat.api.MenuItem.Check;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * The menus of one window's list, for every window alike: a chat's or a server's, a folder's, the list's own
 * ({@link ChatList#HEADER}: mark a server's channels read, a new folder among the folders) and a network's on the rail
 * ({@link RailViews}), with the questions their items ask.
 * What an item does is worked out again when it's chosen, from the chat as it is then: an item no longer offered is
 * refused, never done from what the window drew.
 */
final class ChatMenus {
    /** A name longer than this is cut in a menu, which doesn't shorten its items by itself. */
    static final int NAME_MAX = 40;
    private static final String REMIND = "remind:";
    private static final String IN_FOLDER = "folder:";
    private static final String OUT_OF_FOLDER = "unfolder:";

    private final WindowViews views;
    private final String window;

    ChatMenus(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private ChatService svc() { return views.service(); }

    /** Row {@code rowId}'s menu as it is now; none for a row that has none (a server to add, a channel to join, one gone). */
    List<MenuItem> menu(String rowId) {
        if (ChatList.HEADER.equals(rowId)) return header();
        Network network = RailViews.network(rowId);
        if (network != null) return new RailViews(views, window).menu(network);
        if (rowId.startsWith(ChatList.FOLDER_PREFIX)) {
            Folder f = folder(rowId.substring(ChatList.FOLDER_PREFIX.length()));
            return f == null ? List.of() : folderMenu(f);
        }
        Chat c = svc().chat(rowId);
        if (c == null) return List.of();
        return c.space() ? serverMenu(c) : chatMenu(c);
    }

    /**
     * Does item {@code itemId} of row {@code rowId}'s menu, with {@code text} as the answer to its question: refused with
     * {@code menu.gone} when the menu, worked out again, no longer offers it enabled, and with {@code folders.dialog.nameNeeded}
     * for a blank name.
     */
    CompletableFuture<Void> act(String rowId, String itemId, String text) {
        if (ChatList.OPTIONS.equals(itemId)) return options(rowId);
        MenuItem item = MenuItem.find(menu(rowId), itemId);
        if (item == null || !item.enabled() || !item.items().isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
        }
        Ask ask = item.ask();
        if (ask != null && ask.field() != null && text.isBlank()) {
            return CompletableFuture.failedFuture(new IllegalArgumentException(I18n.t("folders.dialog.nameNeeded")));
        }
        if (ChatList.HEADER.equals(rowId)) return header(itemId, text);
        Network network = RailViews.network(rowId);
        if (network != null) return new RailViews(views, window).act(network, itemId);
        if (rowId.startsWith(ChatList.FOLDER_PREFIX)) {
            Folder f = folder(rowId.substring(ChatList.FOLDER_PREFIX.length()));
            return f == null ? gone() : folder(f, itemId, text);
        }
        Chat c = svc().chat(rowId);
        return c == null ? gone() : chat(c, itemId, text);
    }

    /** Archives {@code c} (or not); a whole Discord server archived says to this window, once it is, when its rooms go. */
    private CompletableFuture<Void> setArchived(ChatService svc, Chat c, boolean on) {
        CompletableFuture<Void> done = svc.setArchived(c.id(), on);
        if (!on) return done;
        return done.thenRun(() -> {
            String notice = DiscordArchiveTexts.archived(svc, c);
            if (notice != null) views.toasts().tellLong(window, notice);
        });
    }

    /**
     * The open chat's own options ({@link ChatList#info}'s last action), over it: the panel is the open chat's, so one
     * that isn't open (another opened meanwhile) is refused, as a server, which has none.
     */
    private CompletableFuture<Void> options(String chatId) {
        Chat c = svc().chat(chatId);
        if (c == null || c.space() || !chatId.equals(views.states().of(window).place().chatId())) return gone();
        views.settings(window).show(app.unichat.api.SettingsPages.CHAT);
        return done();
    }

    private static CompletableFuture<Void> gone() {
        return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("menu.gone")));
    }

    // ---- what's offered

    private List<MenuItem> chatMenu(Chat c) {
        List<MenuItem> out = new ArrayList<>();
        out.add(plain(c.isUnread() ? "read" : "unread", I18n.t(c.isUnread() ? "chatMenu.markRead" : "chatMenu.markUnread"), false));
        everyday(c, out);
        out.add(reminders(c));
        out.add(plain(c.lowPriority() ? "toInbox" : "lowPriority", I18n.t(c.lowPriority() ? "chatMenu.toInbox" : "chatMenu.toLowPriority"), true));
        out.add(archive(c, false));
        folders(c, out);
        out.add(new MenuItem("leave", I18n.t(c.group() ? "chatMenu.leaveGroup" : "chatMenu.deleteChat"), true, Check.NONE, true, true,
                null, List.of()));
        return List.copyOf(out);
    }

    /** A server: what makes sense for something that holds chats (nothing to read or leave as one). */
    private List<MenuItem> serverMenu(Chat c) {
        List<MenuItem> out = new ArrayList<>();
        everyday(c, out);
        out.add(archive(c, true));
        folders(c, out);
        return List.copyOf(out);
    }

    private static void everyday(Chat c, List<MenuItem> out) {
        out.add(plain(c.favorite() ? "unfavorite" : "favorite", I18n.t(c.favorite() ? "chatMenu.unfavorite" : "chatMenu.favorite"), false));
        out.add(plain(c.pinned() ? "unpin" : "pin", I18n.t(c.pinned() ? "chatMenu.unpin" : "chatMenu.pin"), false));
        out.add(plain(c.muted() ? "unmute" : "mute", I18n.t(c.muted() ? "chatMenu.unmute" : "chatMenu.mute"), false));
    }

    private static MenuItem archive(Chat c, boolean separated) {
        return plain(c.archived() ? "unarchive" : "archive", I18n.t(c.archived() ? "chatMenu.unarchive" : "chatMenu.archive"), separated);
    }

    private MenuItem reminders(Chat c) {
        List<MenuItem> times = new ArrayList<>(List.of(
                plain(REMIND + "1h", I18n.t("chatMenu.in1h"), false),
                plain(REMIND + "3h", I18n.t("chatMenu.in3h"), false),
                plain(REMIND + "tomorrow", I18n.t("chatMenu.tomorrow9"), false),
                plain(REMIND + "monday", I18n.t("chatMenu.nextMonday"), false)));
        Instant at = c.reminderAt();
        if (at != null) {
            times.add(plain(REMIND + "clear", I18n.t("chatMenu.clearReminder", Formats.listStamp(at, views.clock().instant(), zone())), true));
        }
        return new MenuItem("remind", I18n.t("chatMenu.remind"), true, Check.NONE, false, false, null, List.copyOf(times));
    }

    /** One tick per folder, so a chat can be in several, and a new folder that starts with it; then, inside a folder, out of it. */
    private void folders(Chat c, List<MenuItem> out) {
        if (!FolderRows.canHold(c)) return;
        List<MenuItem> items = new ArrayList<>();
        for (Folder f : svc().folders()) {
            boolean in = f.chatKeys().contains(c.prefKey());
            items.add(new MenuItem((in ? OUT_OF_FOLDER : IN_FOLDER) + f.id(), shortName(f.name()), true, in ? Check.ON : Check.OFF,
                    false, false, null, List.of()));
        }
        items.add(newFolder("chatMenu.newFolder", !items.isEmpty()));
        out.add(new MenuItem("folders", I18n.t("chatMenu.folders"), true, Check.NONE, false, false, null, List.copyOf(items)));
        Folder open = openFolder();
        if (open != null && open.chatKeys().contains(c.prefKey())) out.add(plain("removeFromFolder", I18n.t("folders.removeFromThis"), false));
    }

    /** The folder the list shows the chats of, if any (not while a server's channels cover it). */
    private @Nullable Folder openFolder() {
        Place p = views.states().of(window).place();
        String id = p.folderId();
        return p.view() != View.FOLDERS || id == null || p.spaceId() != null ? null : folder(id);
    }

    private List<MenuItem> folderMenu(Folder f) {
        Ask delete = new Ask(I18n.t("folders.dialog.confirmDelete", shortName(f.name())), null, "", I18n.t("folders.delete"),
                I18n.t("folders.dialog.cancel"), true);
        return List.of(
                new MenuItem("rename", I18n.t("folders.rename"), true, Check.NONE, false, false,
                        nameAsk(f.name(), I18n.t("folders.dialog.save")), List.of()),
                plain(f.favorite() ? "folderUnfavorite" : "folderFavorite", I18n.t(f.favorite() ? "folders.unfavorite" : "folders.favorite"), false),
                new MenuItem("delete", I18n.t("folders.delete"), true, Check.NONE, true, true, delete, List.of()));
    }

    /** The list's own: over a server's channels its header's, among the folders' names a new folder. */
    private List<MenuItem> header() {
        Place p = views.states().of(window).place();
        if (p.spaceId() == null && p.folderId() == null) return p.view() == View.FOLDERS ? List.of(newFolder("folders.new", false)) : List.of();
        Header h = views.lists(window).read().header(); // a header's actions follow its rows (a server's channels unread): only then is the list built
        return h == null ? List.of() : h.actions();
    }

    /** A server's header: its channels read at once, offered while one is unread. */
    static List<MenuItem> serverActions(List<Row> channels) {
        boolean unread = channels.stream().anyMatch(r -> r.kind() == Kind.CHAT && r.unread());
        return List.of(new MenuItem("markAllRead", I18n.t("spaceChannels.markAllRead"), unread, Check.NONE, false, false, null, List.of()));
    }

    /** A new folder, named as where it's offered ({@code label}'s key): in a chat's folders, or over the folders' names. */
    private static MenuItem newFolder(String label, boolean separated) {
        return new MenuItem("newFolder", I18n.t(label), true, Check.NONE, false, separated,
                nameAsk("", I18n.t("folders.dialog.create")), List.of());
    }

    private static Ask nameAsk(String initial, String confirm) {
        String name = I18n.t("folders.dialog.name");
        return new Ask(name, name, initial, confirm, I18n.t("folders.dialog.cancel"), false);
    }

    static MenuItem plain(String id, String label, boolean separated) {
        return new MenuItem(id, label, true, Check.NONE, false, separated, null, List.of());
    }

    /** Menu items don't cut their text: a long name would widen the whole menu. */
    static String shortName(String name) {
        return app.unichat.support.Lines.cut(name, NAME_MAX); // between whole characters: never half an emoji
    }

    private @Nullable Folder folder(String id) {
        return svc().folders().stream().filter(f -> f.id().equals(id)).findFirst().orElse(null);
    }

    private ZoneId zone() { return views.clock().getZone(); }

    // ---- what's done

    private CompletableFuture<Void> chat(Chat c, String itemId, String text) {
        ChatService svc = svc();
        String id = c.id();
        if (itemId.startsWith(REMIND)) return svc.setReminder(id, reminder(itemId.substring(REMIND.length())));
        if (itemId.startsWith(IN_FOLDER) || itemId.startsWith(OUT_OF_FOLDER)) {
            boolean in = itemId.startsWith(IN_FOLDER);
            svc.setInFolder(itemId.substring((in ? IN_FOLDER : OUT_OF_FOLDER).length()), c, in);
            return done();
        }
        return switch (itemId) {
            case "read" -> {
                svc.markRead(id);
                yield done();
            }
            case "unread" -> svc.setMarkedUnread(id, true);
            case "favorite", "unfavorite" -> svc.setFavorite(id, "favorite".equals(itemId));
            case "pin", "unpin" -> svc.setPinned(id, "pin".equals(itemId));
            case "mute", "unmute" -> svc.setMuted(id, "mute".equals(itemId));
            case "lowPriority", "toInbox" -> svc.setLowPriority(id, "lowPriority".equals(itemId));
            case "archive", "unarchive" -> setArchived(svc, c, "archive".equals(itemId));
            case "leave" -> svc.leaveChat(id);
            case "newFolder" -> {
                svc.setInFolder(svc.createFolder(text), c, true);
                yield done();
            }
            case "removeFromFolder" -> {
                Folder open = openFolder();
                if (open != null) svc.setInFolder(open.id(), c, false);
                yield done();
            }
            default -> gone();
        };
    }

    /** When a reminder chosen now is due, by the core's clock and zone; null clears it. */
    private @Nullable Instant reminder(String when) {
        Instant now = views.clock().instant();
        LocalDate today = LocalDate.ofInstant(now, zone());
        return switch (when) {
            case "1h" -> now.plus(1, ChronoUnit.HOURS);
            case "3h" -> now.plus(3, ChronoUnit.HOURS);
            case "tomorrow" -> today.plusDays(1).atTime(LocalTime.of(9, 0)).atZone(zone()).toInstant();
            case "monday" -> today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)).atTime(9, 0).atZone(zone()).toInstant();
            default -> null;
        };
    }

    private CompletableFuture<Void> folder(Folder f, String itemId, String text) {
        ChatService svc = svc();
        switch (itemId) {
            case "rename" -> svc.renameFolder(f.id(), text);
            case "folderFavorite", "folderUnfavorite" -> svc.setFolderFavorite(f.id(), "folderFavorite".equals(itemId));
            case "delete" -> svc.deleteFolder(f.id());
            default -> { return gone(); }
        }
        return done();
    }

    private CompletableFuture<Void> header(String itemId, String text) {
        switch (itemId) {
            case "markAllRead" -> {
                for (Row r : views.lists(window).read().rows()) if (r.kind() == Kind.CHAT && r.unread()) svc().markRead(r.id());
            }
            case "newFolder" -> svc().createFolder(text);
            default -> { return gone(); }
        }
        return done();
    }

    private static CompletableFuture<Void> done() {
        return CompletableFuture.completedFuture(null);
    }
}
