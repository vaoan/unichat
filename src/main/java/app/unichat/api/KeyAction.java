package app.unichat.api;

import java.util.List;

/**
 * Everything a key, or the command bar, can do in a window ({@link Keys}, {@link Commands}). {@link #NONE}: nothing.
 * The window's own (moving the focus, an overlay, a message's menu) a window does itself; the core's
 * ({@link Commands#run}) the core does.
 */
@SuppressWarnings("PMD.ExcessivePublicCount") // every action of every part, one list every window and the wire share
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
    // The timeline's own: picking several messages, and moving towards older ones (it stops following the newest).
    PICK, PICK_RANGE, END_PICKING, TOWARDS_OLDER,
    // One of many to choose (a chat to forward to, a picture, an emoji), the search over them (CHOOSE: the first found;
    // CHOOSE_FIRST: with nothing written, the first shown, where a part offers one), a sheet, the voice bar.
    CHOOSE, CHOOSE_FIRST, TO_LIST, MOVE_UP, MOVE_DOWN, MOVE_LEFT, MOVE_RIGHT, DISCARD,
    // A picture's viewer (CLOSE leaves full screen, then closes).
    FULL_SCREEN, PREVIOUS, NEXT, FIRST, LAST, PAN_LEFT, PAN_RIGHT, PAN_UP, PAN_DOWN, PICTURE_BIGGER, PICTURE_SMALLER, FIT,
    ACTUAL_SIZE, ROTATE,
    // A video's player (SEEK_0 … SEEK_90: that far into it, in tenths: seekPart).
    PLAY_PAUSE, SEEK_BACK, SEEK_FORWARD, SKIP_BACK, SKIP_FORWARD, LOUDER, QUIETER, MUTE, FASTER, SLOWER, FRAME_NEXT,
    FRAME_PREVIOUS, TO_START, TO_END, SEEK_0, SEEK_10, SEEK_20, SEEK_30, SEEK_40, SEEK_50, SEEK_60, SEEK_70, SEEK_80, SEEK_90,
    // The computer's.
    NEXT_WINDOW, PREVIOUS_WINDOW, BRING_FRONT;

    /**
     * Whether it is the core's to do ({@code Commands.run}): a list, a new chat, archiving or reading the open chat, the
     * text size, older chats. Everything else is the window's (moving the focus, opening Settings, the timeline's and the
     * box's). Every window hands {@code run} exactly these.
     */
    public boolean core() {
        return switch (this) {
            case NEW_CHAT, ARCHIVE, TOGGLE_READ, ZOOM_IN, ZOOM_OUT, ZOOM_RESET, VIEW_INBOX, VIEW_UNREAD, VIEW_FAVORITES,
                    VIEW_LOW_PRIORITY, VIEW_ARCHIVED, LOAD_OLDER -> true;
            default -> false;
        };
    }

    /** {@link #SEEK_0} … {@link #SEEK_90}, in order: the n-th goes n tenths into the video. */
    private static final List<KeyAction> SEEKS = List.of(SEEK_0, SEEK_10, SEEK_20, SEEK_30, SEEK_40, SEEK_50, SEEK_60, SEEK_70, SEEK_80, SEEK_90);

    /** For {@link #SEEK_0} … {@link #SEEK_90}, how far into the video it goes (0 to 0.9); -1 for any other. */
    public double seekPart() {
        int tenths = SEEKS.indexOf(this);
        return tenths < 0 ? -1 : tenths / 10.0;
    }

    /** The action that goes {@code tenths} (0 to 9) tenths into the video. */
    public static KeyAction seek(int tenths) {
        return SEEKS.get(tenths);
    }
}
