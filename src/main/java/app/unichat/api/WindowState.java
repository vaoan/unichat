package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * One window's place, kept in the core so a window closed (its process ended, even) and opened again finds it as it
 * was: which list it shows, what it searched, the network, account, folder and server open in it, the sheet over it,
 * the chat open and the side panel's tab; and every chat's draft, which is
 * the chat's and so the same in every window. A window tells it what the person did; it never keeps any of it alone.
 */
public interface WindowState {
    /** Which chats the list shows. */
    enum View { INBOX, UNREAD, FAVORITES, LOW_PRIORITY, ARCHIVED, FOLDERS }

    /**
     * A sheet over the window (new chat, loading older chats, settings), for a network or none, and the page it shows
     * ("" for its first).
     */
    record Sheet(Kind kind, @Nullable Network network, String page) {
        /** Which sheet. */
        public enum Kind { NONE, NEW_CHAT, OLDER_CHATS, SETTINGS }

        /** No sheet: the window shows its list and chat. */
        public static final Sheet NONE = new Sheet(Kind.NONE, null, "");
    }

    /**
     * Where a window is: its list and search, the chat open (null for none), the side panel's tab ("" for none), the
     * network and account the list shows (null for all), the folder and the server open in it (null for none) and the
     * sheet over it. Each {@code with…} changes one part and nothing else: the rules of moving are the core's methods.
     */
    record Place(View view, String search, @Nullable String chatId, String sideTab, @Nullable Network network,
                 @Nullable String accountId, @Nullable String folderId, @Nullable String spaceId, Sheet sheet) {
        /** A window that has never been anywhere. */
        public static final Place START = new Place(View.INBOX, "", null, "", null, null, null, null, Sheet.NONE);

        public Place withView(View v) { return new Place(v, search, chatId, sideTab, network, accountId, folderId, spaceId, sheet); }

        public Place withSearch(String q) { return new Place(view, q, chatId, sideTab, network, accountId, folderId, spaceId, sheet); }

        public Place withChat(@Nullable String id) { return new Place(view, search, id, sideTab, network, accountId, folderId, spaceId, sheet); }

        public Place withSideTab(String tab) { return new Place(view, search, chatId, tab, network, accountId, folderId, spaceId, sheet); }

        /** The network shown ({@code n}, null for all) and its account ({@code id}, null for all of it). */
        public Place withNetwork(@Nullable Network n, @Nullable String id) {
            return new Place(view, search, chatId, sideTab, n, id, folderId, spaceId, sheet);
        }

        public Place withFolder(@Nullable String id) { return new Place(view, search, chatId, sideTab, network, accountId, id, spaceId, sheet); }

        public Place withSpace(@Nullable String id) { return new Place(view, search, chatId, sideTab, network, accountId, folderId, id, sheet); }

        public Place withSheet(Sheet s) { return new Place(view, search, chatId, sideTab, network, accountId, folderId, spaceId, s); }
    }

    Place place();

    /** Shows {@code view}, leaving the server and folder open; the folders show every network, unsearched. */
    void show(View view);

    /**
     * Shows network {@code n} (null for all) and its account {@code accountId} (null for all of it), keeping the list
     * chosen but for the archive and the folders, which are places of their own and give way to the inbox.
     */
    void showNetwork(@Nullable Network n, @Nullable String accountId);

    /** Opens folder {@code folderId} among the folders, or goes back to their names with null. */
    void openFolder(@Nullable String folderId);

    /** Opens server {@code spaceId} over the list (its channels), or closes it with null. */
    void openSpace(@Nullable String spaceId);

    /** Puts sheet {@code s} over the window. */
    void showSheet(Sheet s);

    /** Takes the sheet away. */
    void closeSheet();

    /** Searches {@code text} ("" for nothing); a search covers every list, so it leaves the folders and the server open. */
    void search(String text);

    /** Opens {@code chatId}, or none with null; an id the core doesn't know yet is kept as it is (the next sync may bring it). */
    void open(@Nullable String chatId);

    void sideTab(String tab);

    /** What was written in {@code chatId} and not sent; "" for nothing. */
    String draft(String chatId);

    /** Keeps {@code text} as {@code chatId}'s draft; "" lets it go. */
    void setDraft(String chatId, String text);

    /**
     * Keeps where {@code chatId} was being read: the message at the top of what the window showed, "" for its newest (the
     * bottom, following what arrives).
     */
    void scrolledTo(String chatId, String messageId);

    /** Where {@code chatId} was being read: a message's id, or "" for its newest. */
    String scrolled(String chatId);

    /**
     * Where a window opening {@code chatId} starts: the message (its id) the person left it read at on another of their
     * computers, given once (to the first window opening it; reading it here first lets it go), else "" for its newest.
     */
    String openedAt(String chatId);

    /** The window has the focus, or lost it: notices go to the one that had it last, and none for a chat it shows focused. */
    void focus(boolean focused);

    /**
     * Whether the window is on screen (not minimised, not hidden): a window there counts as shown until it says it isn't,
     * and nobody seeing any window pauses what only matters to someone looking (the cloud's media).
     */
    void shown(boolean shown);

    /** Whether the window can show notices itself (a browser's permission). */
    void canNotify(boolean can);

    /**
     * The window is going, and {@code why}: told before its link to the core closes, the first reason the one kept. The
     * core says it in its log as the window goes; one that goes without saying (crashed, killed) is said as that.
     */
    void ending(WindowEnd why);

    /** Hears this window's place each time it changes; null stops. */
    void onPlace(@Nullable Consumer<Place> listener);

    /**
     * Hears the core's notices for this window: a message or reminder when it can show notices and had the focus last,
     * and every chat read (its notices go); null stops.
     */
    void onNotice(@Nullable Consumer<Notice> listener);

    /** Hears the unread count every window shows: as it is now, then each time it changes; null stops. */
    void onCount(@Nullable Consumer<Integer> listener);

    /** Hears the window's title as the core says it (the unread count in it): as it is now, then as it changes; null stops. */
    void onTitle(@Nullable Consumer<String> listener);

    /** Hears the core asking this window to come forward, at a chat ("" for where it is); null stops. */
    void onBring(@Nullable Consumer<String> listener);

    /**
     * Hears the core asking this window to quit the whole Unichat ("Salir" in the tray): the window finishes its own work
     * (what's waiting is sent), then asks for the end itself ({@link Welcome#quit}); null stops.
     */
    void onQuit(@Nullable Runnable listener);
}
