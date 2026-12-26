package app.unichat.api;

/**
 * Everything a key, or the command bar, can do in a window ({@link Keys}, {@link Commands}). {@link #NONE}: nothing.
 * The window's own (moving the focus, an overlay, a message's menu) a window does itself; the core's
 * ({@link Commands#run}) the core does.
 */
public enum KeyAction {
    NONE,
    // The window.
    COMMAND_BAR, NEW_CHAT, SETTINGS, FOCUS_COMPOSER, FOCUS_SEARCH, CLEAR_SEARCH, CLOSE,
    PREVIOUS_CHAT, NEXT_CHAT, PREVIOUS_UNREAD, NEXT_UNREAD, ARCHIVE, TOGGLE_READ, INFO, AI_DRAFT, AI_FIX,
    NEXT_ZONE, PREVIOUS_ZONE, ZOOM_IN, ZOOM_OUT, ZOOM_RESET,
    VIEW_INBOX, VIEW_UNREAD, VIEW_FAVORITES, VIEW_LOW_PRIORITY, VIEW_ARCHIVED, FOLDERS, ACCOUNTS, ADD_ACCOUNT, LOG_OUT,
    LOAD_OLDER, PASTE_INTO_CHAT, TYPE_INTO_COMPOSER,
    // A message in the timeline.
    REPLY, TRANSCRIBE, EDIT, PLAY, COPY, MESSAGE_MENU, TO_COMPOSER,
    // The message box.
    SEND, NEW_LINE, SELECT_LINE_UP, SELECT_LINE_DOWN, SELECT_TO_START, SELECT_TO_END, CANCEL_MODE, EDIT_LAST,
    BOLD, UNDERLINE, STRIKE,
    // The computer's.
    NEXT_WINDOW, PREVIOUS_WINDOW, BRING_FRONT
}
