package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's chat list as the core draws it ({@link #view}): its title, the choices above it (filters, accounts),
 * the favorites, the header of a server or folder open, its rows and what it says when it has none. A window draws it
 * as it comes, again at each {@link #onChanged}, and tells the core what the person chose ({@link #choose}). Whatever
 * strangers wrote (names, previews) is in it as text.
 */
public interface ChatList {
    /** The row id of the list's own menu ({@link #menu}): what a server's channels or the folders' names offer. */
    String HEADER = "header";

    /** A folder's row id is this and the folder's id. */
    String FOLDER_PREFIX = "folder:";

    /** The rail's inbox: every network's chats ({@link #choose}). */
    String RAIL_INBOX = "rail:inbox";

    /**
     * A list gone to from anywhere, as ⌘1–4 and the command bar go ({@link #choose}): this and a {@link WindowState.View}'s
     * name; the list shows it, its search cleared.
     */
    String GO_PREFIX = "go:";

    /** A network's rail button is this and the network's name: its choice and its menu's row id ({@link #menu}). */
    String NETWORK_PREFIX = "network:";

    /** The open chat's own options among its {@link #info} actions: {@link #act} puts them over the window. */
    String OPTIONS = "options";
    /** The info panel's round that stars the chat ({@link Action#icon}), which a window's header also offers. */
    String FAVORITE_ROUND = "favorite";
    /** The info panel's round that archives the chat, which a window's header also offers. */
    String ARCHIVE_ROUND = "archive";

    /**
     * The whole list: its {@code title}, whether it offers a new chat, the {@code filters} and {@code accounts} to
     * choose from (none when not offered), the {@code favorites}, the {@code header} of a server or folder open (null
     * for none), the {@code rows}, the text it shows with no rows ({@code empty}) and whether it offers to recover from
     * the cloud.
     */
    record ChatListView(String title, boolean offersNewChat, List<Choice> filters, List<Choice> accounts, List<Tile> favorites,
                        @Nullable Header header, List<Row> rows, String empty, boolean offersRecover) {}

    /** Something to choose: its id for {@link #choose}, its label, whether it's the one chosen, its name for a screen reader. */
    record Choice(String id, String label, boolean on, String a11y) {}

    /** Over a server's channels or a folder's chats: its title, the back button's name and its actions ({@link #menu} of {@code "header"}). */
    record Header(String title, String back, List<MenuItem> actions) {}

    /** What a row is: a chat, a server (its channels inside), a server still to add, a channel still to join, a folder. */
    enum Kind { CHAT, SERVER, OFFER, UNJOINED, FOLDER }

    /**
     * One row: its {@code id} (the chat's, {@code offer:<id>}, {@code folder:<id>}), what it is, its title and
     * picture, the account it's of (null unless the network has several and none is chosen), the time of its last
     * activity, its preview (who's typing while {@code typing}), whether it's unread, its marks, its badge (null for
     * none), whether it's the chat open, and what a screen reader says for it.
     */
    record Row(String id, Kind kind, String title, Picture picture, @Nullable AccountTag account, String stamp, String preview,
               boolean typing, boolean unread, Marks marks, @Nullable Badge badge, boolean current, String a11y) {}

    /**
     * A row's picture: the initials and their colour shown until the picture at {@code url} (null for none) is loaded, and
     * the network's badge over it (null when network badges are off): which network, and how a window without its
     * logos draws it ({@code networkBadge}).
     */
    record Picture(String initials, String color, @Nullable String url, @Nullable Network network, @Nullable NetworkBadge networkBadge) {
        /** With {@code network}'s badge, or none. */
        public Picture(String initials, String color, @Nullable String url, @Nullable Network network) {
            this(initials, color, url, network, network == null ? null : new NetworkBadge(network.badgeLetter(), network.color()));
        }

        /** The picture of {@code title} (whose colour {@code id} picks) at {@code url}, with {@code network}'s badge when {@code badges}. */
        public static Picture of(String title, String id, @Nullable String url, Network network, boolean badges) {
            return new Picture(app.unichat.support.Formats.initials(title), app.unichat.support.Formats.color(id), url, badges ? network : null);
        }
    }

    /** A network's badge as a window draws it without the network's logo: its letter, on the network's colour. */
    record NetworkBadge(String letter, String color) {}

    /** Which of several accounts a row is of: its short name, the whole one as said (a tooltip) and its colour. */
    record AccountTag(String shortName, String name, String color) {}

    /** A row's marks: a reminder set, muted, pinned. */
    record Marks(boolean reminder, boolean muted, boolean pinned) {}

    /** A row's badge: its text ("" for a {@code dot}), and whether the chat is muted. */
    record Badge(String text, boolean dot, boolean muted) {}

    /**
     * A favorite: the row it opens ({@code rowId}, {@code kind}), its short name and its whole one, picture, unread dot,
     * whether it's the chat open, what a screen reader says, and the "+N" button's name when the row is cut before it.
     */
    record Tile(String rowId, Kind kind, String name, String whole, Picture picture, boolean unread, boolean current, String a11y,
                String moreA11y) {}

    /**
     * The rail beside the list, top to bottom: its {@code places} (the inbox, the folders), a button per network in use,
     * the places {@code below} them (the archive, shown dimmed), adding an account, and the settings' gear.
     */
    record RailView(List<RailButton> places, List<RailButton> networks, List<RailButton> below, RailButton addAccount,
                    RailButton settings) {}

    /**
     * One rail button: its id for {@link #choose} (a network's for {@link #menu} too), its {@code label} (the tooltip: a
     * network's name, its accounts and how it is; the gear's what the cloud is doing), its network (null for none),
     * whether it's where the window is, its unread chats and their {@code badge} ("" for none), what a screen reader
     * says, its mark and, on the gear, how far the cloud's round got ({@code ring}, 0 to 1; -1 for none).
     */
    record RailButton(String id, String label, @Nullable Network network, boolean active, long unread, String badge, String a11y,
                      Mark mark, double ring) {
        /** How a network's accounts are: well, a session closed (link again), or reconnecting. */
        public enum Mark { NONE, BROKEN, RECOVERING }
    }

    /**
     * A chat's panel beside it: under its name, the network and whether it's a group ({@code subtitle}); the reminder set
     * ("" for none); its {@code actions}, each told back to {@link #act} with the chat's id; and its members under
     * {@code membersTitle} (none, and "", where they aren't listed: a direct chat of two).
     */
    record Info(String subtitle, String reminder, List<Action> actions, String membersTitle, List<Person> members) {}

    /**
     * One of the panel's actions: what leads it ({@code icon}: {@code mute}, {@code favorite}, {@code pin}, {@code archive},
     * {@code lowPriority}, {@code options}) and its item, ticked {@code ON} while it's on, its label what a tooltip and a
     * screen reader say.
     */
    record Action(String icon, MenuItem item) {}

    /** A member: its id and name (its picture's initials), as shown ({@code shown}: "Ana (you)" for oneself) and its picture's address. */
    record Person(String id, String name, String shown, @Nullable String avatarUrl) {}

    /** Chat {@code chatId}'s panel as it is now; for one the session doesn't have, an empty one. */
    @Reads
    Info info(String chatId);

    /** The list as it is now. */
    @Reads
    ChatListView view();

    /** The rail as it is now: it changes with the list ({@link #onChanged}). */
    @Reads
    RailView rail();

    /**
     * The person chose {@code choiceId}: {@code view:<View>} a filter, {@code account:<id>} an account
     * ({@code account:} for all), {@code newChat} the new chat sheet, {@code recover} the cloud's recovery, {@code back}
     * out of the server or folder open; or a rail button: {@link #RAIL_INBOX} every network, {@code view:FOLDERS} the
     * folders, {@code view:ARCHIVED} every network's archive unsearched, {@code network:<N>} a network, {@code addAccount}
     * the settings' accounts, {@code settings} the settings (on the cloud while files go up). An id the list doesn't know
     * changes nothing.
     */
    void choose(String choiceId);

    /**
     * The person opened row {@code rowId}: a chat opens (an archived one in the archive, unless a search or the folders
     * show it where it is) and is read; a server shows its channels, all asked for once; a server to add is added and a
     * channel to join joined, saying so in this window's toasts, the channel opened once the bridge has it (after 30 s it
     * only says it joined); a folder shows its chats. An id that is none of them changes nothing.
     */
    void open(String rowId);

    /**
     * Chat {@code chatId} opened from outside the list (a notice, the core bringing the window, a new chat's room): a
     * channel inside its server, the list left as it is (no move to the archive). One the session doesn't have yet is
     * said to be opening and opens when it arrives; after 20 s the window is told it's slow, and it never opens later.
     */
    void openChat(String chatId);

    /**
     * Row {@code rowId}'s menu as the core offers it now: a chat's or a server's (by its id), a folder's
     * ({@code folder:<id>}), the list's own ({@code "header"}: a server's channels all read, a new folder among the
     * folders), or a bridged network's rail button ({@code network:<N>}: all its accounts, each of several, its older
     * chats, another account). None for a row without one. Each item's id is the core's, to give back to {@link #act}.
     */
    List<MenuItem> menu(String rowId);

    /**
     * The person chose item {@code itemId} of row {@code rowId}'s menu, answering its question with {@code text} ("" for
     * none). The core works the menu out again first: an item it no longer offers, or offers disabled, fails with the
     * reason to show ("menu.gone"), and so does a blank name.
     */
    CompletableFuture<Void> act(String rowId, String itemId, String text);

    /** The pictures of the most recent chats (newest first, at most 150), for a window to have ready before they're shown. */
    @Reads
    List<String> recentPictures();

    /** Hears that the list changed (ask {@link #view} again): at most once per 250 ms, and at once when the window moves; null stops. */
    void onChanged(@Nullable Runnable listener);
}
