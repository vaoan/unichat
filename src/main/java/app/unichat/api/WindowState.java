package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * One window's place, kept in the core so a window closed (its process ended, even) and opened again finds it as it
 * was: which list it shows, what it searched, the chat open and the side panel's tab; and every chat's draft, which is
 * the chat's and so the same in every window. A window tells it what the person did; it never keeps any of it alone.
 */
public interface WindowState {
    /** Which chats the list shows. */
    enum View { INBOX, UNREAD, FAVORITES, LOW_PRIORITY, ARCHIVED, FOLDERS }

    /** Where a window is: its list, its search, the chat open (null for none) and the side panel's tab ("" for none). */
    record Place(View view, String search, @Nullable String chatId, String sideTab) {
        /** A window that has never been anywhere. */
        public static final Place START = new Place(View.INBOX, "", null, "");
    }

    /** A list a window can show, and its name in the person's language. */
    record Named(View view, String name) {}

    /** The lists a window offers, in order, each with its name: a window draws them as they come. */
    java.util.List<Named> views();

    Place place();

    void show(View view);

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

    /** The window has the focus, or lost it: notices go to the one that had it last, and none for a chat it shows focused. */
    void focus(boolean focused);

    /**
     * Whether the window is on screen (not minimised, not hidden): a window there counts as shown until it says it isn't,
     * and nobody seeing any window pauses what only matters to someone looking (the cloud's media).
     */
    void shown(boolean shown);

    /** Whether the window can show notices itself (a browser's permission). */
    void canNotify(boolean can);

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
