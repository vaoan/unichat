package app.unichat.service;

import app.unichat.api.ChatList;
import app.unichat.api.Core;
import app.unichat.api.MenuItem;
import app.unichat.api.WindowState;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.Sheet;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's {@link ChatList}: its list drawn from where the window is ({@link WindowState.Place}) and the session's
 * chats, accounts and folders; what the person chooses moves the window's place by the core's rules.
 */
final class ChatLists implements ChatList {
    /** The filters, in the order shown, with their labels' keys. */
    private static final List<View> FILTERS = List.of(View.INBOX, View.UNREAD, View.FAVORITES, View.LOW_PRIORITY);
    private static final String VIEW = "view:";
    private static final String ACCOUNT = "account:";

    private final WindowViews views;
    private final String window;

    ChatLists(WindowViews views, String window) {
        this.views = views;
        this.window = window;
    }

    private WindowState state() { return views.states().of(window); }

    @Override
    public ChatListView view() {
        views.listChanges().asking(window, true);
        ChatListView v = drawn(true);
        views.listChanges().answered(window, v);
        return v;
    }

    /** The list as it is now, for the core's own reading (a menu's actions): no answer to the window, which keeps its own. */
    ChatListView read() {
        return drawn(true);
    }

    /** Each list's name: the one every window's list shows over it. */
    static String title(View v) {
        return I18n.t(switch (v) {
            case INBOX -> "chatList.title.inbox";
            case UNREAD -> "chatList.title.unread";
            case FAVORITES -> "chatList.title.favorites";
            case LOW_PRIORITY -> "chatList.title.lowPriority";
            case ARCHIVED -> "chatList.title.archived";
            case FOLDERS -> "chatList.title.folders";
        });
    }

    /**
     * The list as it is now, answered to no one: the window has what {@link #view} last gave it. {@code asked}: for a
     * window (a server's channels and the servers to add are asked of the bridge); else only looked at, asking nothing.
     */
    private ChatListView drawn(boolean asked) {
        ChatService svc = views.service();
        Place p = state().place();
        ChatFilter f = ChatFilter.of(p);
        List<Chat> all = svc.chats();
        List<Account> accounts = svc.accounts();
        ChatRows.Context x = new ChatRows.Context(accounts, p.accountId(), Core.preferences().showNetworkBadges(), p.chatId(),
                views.clock().instant(), views.clock().getZone());
        String spaceId = p.spaceId();
        Chat server = spaceId == null || f.searching() ? null : svc.chat(spaceId);
        boolean folders = p.view() == View.FOLDERS;
        Network n = f.network();
        String title = folders ? title(View.FOLDERS) : n != null ? n.displayName() : title(f.listView());
        if (server != null) return channels(title, server, p, f, all, x, asked);
        if (folders) return folders(title, p, all, x);
        InboxRows.Rows inbox = InboxRows.build(all, f, views.offers().names(), views.trees());
        List<Row> rows = new ArrayList<>();
        for (Chat c : inbox.rows()) rows.add(c.space() ? ChatRows.server(c, inbox, x) : ChatRows.chat(c, x));
        rows.addAll(offerRows(p, f, x, asked));
        boolean noNetwork = !f.searching() && f.view() != ChatFilter.View.ARCHIVE && !f.unreadOnly()
                && accounts.stream().noneMatch(a -> a.status() == AccountStatus.CONNECTED);
        String empty = f.searching() ? I18n.t("chatList.empty.noResults", f.query())
                : f.view() == ChatFilter.View.ARCHIVE ? I18n.t("chatList.empty.noArchived")
                : f.unreadOnly() ? I18n.t("chatList.empty.allRead")
                : noNetwork ? I18n.t("chatList.empty.noNetwork")
                : I18n.t("chatList.empty.none");
        // A fresh computer, as Ajustes → Cuentas offers it: a bridge to sign in through and a cloud to bring them from.
        boolean recover = noNetwork && accounts.isEmpty() && CloudRecovery.offered(svc, views.cloud());
        return new ChatListView(title, true, filters(p), accountChoices(p, f, all, accounts), favorites(p, f, all, inbox, x), null,
                List.copyOf(rows), empty, recover);
    }

    /** A server's channels over the list: the ones you're in, newest first, then those to join. */
    private ChatListView channels(String title, Chat server, Place p, ChatFilter f, List<Chat> all, ChatRows.Context x, boolean asked) {
        if (asked) views.offers().opened(server.id());
        InboxRows.Rows in = InboxRows.channels(all, server.id(), f.accountId(), views.offers().names(), views.trees());
        List<Row> rows = in.rows().stream().map(c -> in.unjoined().contains(c.id()) ? ChatRows.unjoined(c, x) : ChatRows.chat(c, x)).toList();
        String back = I18n.t(p.view() == View.FOLDERS ? "chatList.backToFolder" : "chatList.backToInbox");
        return new ChatListView(title, p.view() != View.FOLDERS, List.of(), List.of(), List.of(), new Header(server.title(), back, ChatMenus.serverActions(rows)),
                rows, I18n.t("spaceChannels.loading"), false);
    }

    /** The folders: their names, or the chats of the one open (one deleted meanwhile is the names again). */
    private ChatListView folders(String title, Place p, List<Chat> all, ChatRows.Context x) {
        List<Folder> folders = views.service().folders();
        FolderRows.Servers servers = new FolderRows.Servers(all, views.trees());
        Folder open = folders.stream().filter(fo -> fo.id().equals(p.folderId())).findFirst().orElse(null);
        // One deleted (here or elsewhere) is let go in the place too, so no window comes back into it.
        if (open == null && p.folderId() != null) views.states().of(window).openFolder(null);
        if (open != null) {
            List<Row> rows = FolderRows.chatsIn(open, servers).stream()
                    .map(c -> c.space() ? ChatRows.server(c, servers.channels(c), x) : ChatRows.chat(c, x)).toList();
            return new ChatListView(title, false, List.of(), List.of(), List.of(), new Header(open.name(), I18n.t("folders.back"), List.of()),
                    rows, I18n.t("folders.empty"), false);
        }
        List<Row> rows = new ArrayList<>();
        for (Folder fo : folders) {
            List<Chat> in = FolderRows.chatsIn(fo, servers);
            rows.add(ChatRows.folder(fo, FolderRows.unread(fo, servers), FolderRows.latest(in), in.size(), x));
        }
        return new ChatListView(title, false, List.of(), List.of(), List.of(), null, List.copyOf(rows), I18n.t("folders.none"), false);
    }

    /** The quick filters, the one shown on (none in the archive). */
    private static List<Choice> filters(Place p) {
        List<Choice> out = new ArrayList<>();
        for (View v : FILTERS) {
            String label = I18n.t(switch (v) {
                case UNREAD -> "chatList.chip.unread";
                case FAVORITES -> "chatList.chip.favorites";
                case LOW_PRIORITY -> "chatList.chip.lowPriority";
                default -> "chatList.chip.all";
            });
            out.add(new Choice(VIEW + v.name(), label, p.view() == v, label));
        }
        return List.copyOf(out);
    }

    /**
     * "All · Personal · Work", only for a network with several accounts, unsearched, and only when every chat of it
     * knows its account: otherwise one would silently hide chats (bridges don't always say which login a portal is of).
     */
    private static List<Choice> accountChoices(Place p, ChatFilter f, List<Chat> all, List<Account> accounts) {
        Network n = f.network();
        if (n == null || f.searching()) return List.of();
        List<Account> of = Accounts.of(accounts, n);
        boolean attributed = all.stream().filter(c -> c.network() == n && !c.bridgeBot()).allMatch(c -> c.accountId() != null);
        if (of.size() < 2 || !attributed) return List.of();
        List<Choice> out = new ArrayList<>();
        String everyone = I18n.t("chatList.allAccounts");
        out.add(new Choice(ACCOUNT, everyone, p.accountId() == null, everyone));
        for (Account a : of) {
            String name = Accounts.name(a);
            out.add(new Choice(ACCOUNT + a.id(), name, a.id().equals(p.accountId()), name));
        }
        return List.copyOf(out);
    }

    /** The favorites: in the inbox only, unsearched; the favorite folders after them, with no network shown. */
    private List<Tile> favorites(Place p, ChatFilter f, List<Chat> all, InboxRows.Rows inbox, ChatRows.Context x) {
        if (p.view() != View.INBOX || f.searching()) return List.of();
        Network n = f.network();
        List<Chat> chats = all.stream().filter(c -> ChatFilter.View.FAVORITES.shows(c) && !c.personalSpace() && !c.bridgeBot()
                && (n == null || c.network() == n)).sorted(ChatFilter.ORDER).toList();
        List<Folder> folders = n == null ? views.service().folders().stream().filter(Folder::favorite).toList() : List.of();
        int size = chats.size() + folders.size();
        List<Tile> out = new ArrayList<>();
        for (Chat c : chats) out.add(ChatRows.tile(c, inbox.unread().getOrDefault(c.id(), 0), out.size(), size, x));
        if (!folders.isEmpty()) {
            FolderRows.Servers servers = new FolderRows.Servers(all, views.trees());
            for (Folder fo : folders) out.add(ChatRows.tile(fo, FolderRows.unread(fo, servers), out.size(), size));
        }
        return List.copyOf(out);
    }

    /**
     * Servers you're in that aren't in Unichat yet (Discord), one row each after the chats: they have no messages. In the
     * inbox only; a search finds them by name.
     */
    private List<Row> offerRows(Place p, ChatFilter f, ChatRows.Context x, boolean asked) {
        if (p.view() != View.INBOX) return List.of();
        Network only = f.network();
        List<Network> nets = only != null ? List.of(only) : Arrays.stream(Network.values()).filter(Network::isBridged).toList();
        List<Row> out = new ArrayList<>();
        for (Network n : nets) {
            for (ChatService.GroupOffer o : asked ? views.offers().offers(n) : views.offers().heard(n)) {
                if (f.searching() && !f.found(o.name())) continue;
                out.add(ChatRows.offer(o, n, views.offers().adding(o.id()), x));
            }
        }
        return out;
    }

    @Override
    public RailView rail() {
        views.listChanges().asking(window, false);
        RailView r = new RailViews(views, window).view();
        views.listChanges().answered(window, r);
        return r;
    }

    @Override
    public void choose(String choiceId) {
        if (!offered(choiceId)) return; // a choice not offered now (an older window's, or made up) changes nothing
        if (new RailViews(views, window).choose(choiceId)) return;
        WindowState s = state();
        Place p = s.place();
        if (choiceId.startsWith(VIEW)) {
            View v = view(choiceId.substring(VIEW.length()));
            if (v != null) s.show(v);
        } else if (choiceId.startsWith(GO_PREFIX)) {
            View v = view(choiceId.substring(GO_PREFIX.length()));
            if (v != null) {
                s.show(v);
                s.search("");
            }
        } else if (choiceId.startsWith(ACCOUNT)) {
            Network n = p.network();
            String id = choiceId.substring(ACCOUNT.length());
            if (n != null) s.showNetwork(n, id.isEmpty() ? null : id);
        } else {
            switch (choiceId) {
                case "newChat" -> s.showSheet(new Sheet(Sheet.Kind.NEW_CHAT, p.network(), ""));
                case "recover" -> s.showSheet(new Sheet(Sheet.Kind.SETTINGS, null, CloudRecovery.PAGE));
                case "back" -> back(s, p);
                default -> { } // a choice this list doesn't know (an older window's) changes nothing
            }
        }
    }

    private static @Nullable View view(String name) {
        return Arrays.stream(View.values()).filter(x -> x.name().equals(name)).findFirst().orElse(null);
    }

    /**
     * Whether the list or the rail, worked out again as they are now, offers {@code id}: an account, a network, recovering
     * or going back only when shown. The views, new chat, the rail's places and the gear are offered in every list (by
     * the keys and the command bar too).
     */
    private boolean offered(String id) {
        if (id.startsWith(ACCOUNT)) return drawn(true).accounts().stream().anyMatch(c -> c.id().equals(id));
        if (id.startsWith(NETWORK_PREFIX)) return new RailViews(views, window).view().networks().stream().anyMatch(b -> b.id().equals(id));
        return switch (id) {
            case "recover" -> drawn(true).offersRecover();
            case "back" -> drawn(true).header() != null;
            default -> true;
        };
    }

    private static void back(WindowState s, Place p) {
        if (p.spaceId() != null) s.openSpace(null);
        else if (p.folderId() != null) s.openFolder(null);
    }

    @Override
    public void open(String rowId) {
        views.opening().open(window, rowId);
    }

    @Override
    public void openChat(String chatId) {
        views.opening().openChat(window, chatId);
    }

    @Override
    public Info info(String chatId) {
        return new ChatInfos(views, window).info(chatId);
    }

    @Override
    public List<MenuItem> menu(String rowId) {
        return new ChatMenus(views, window).menu(rowId);
    }

    @Override
    public CompletableFuture<Void> act(String rowId, String itemId, String text) {
        return new ChatMenus(views, window).act(rowId, itemId, text);
    }

    /** How many of the most recent chats' pictures a window has ready. */
    static final int PICTURES_READY = 150;

    @Override
    public List<String> recentPictures() {
        List<String> out = new ArrayList<>();
        for (Chat c : views.service().chats().stream().filter(c -> !c.bridgeBot() && c.avatarUrl() != null).sorted(ChatFilter.ORDER)
                .limit(PICTURES_READY).toList()) {
            String url = c.avatarUrl();
            if (url != null) out.add(url);
        }
        return List.copyOf(out);
    }

    /** {@code listener} hears a change only when this window's list or rail would draw otherwise than it was answered. */
    @Override
    public void onChanged(@Nullable Runnable listener) {
        ListChanges changes = views.listChanges();
        changes.listen(window, listener, () -> changes.differs(window, drawn(false), new RailViews(views, window).view()));
    }
}
