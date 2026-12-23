package app.unichat.api;

/**
 * The computer's side of what the core tells the person, with or without a window: its notices (Notification Center,
 * Windows' toasts, the tray), the unread count on the menu bar or tray, and its voice.
 */
public interface SystemNotices {
    /** Nothing shown, counted or said (no tray, tests). */
    SystemNotices NONE = new SystemNotices() {
        @Override public boolean show(Notice n) { return false; } // nowhere to show it
        @Override public void count(int unread) { /* nowhere to count it */ }
        @Override public void say(String text) { /* no voice */ }
    };

    /**
     * Shows {@code n}; false when the computer has nowhere to show it (no tray icon, a Mac where the helper's notices
     * aren't allowed): a window then draws it, if one is there.
     */
    boolean show(Notice n);

    /** The inbox's unread chats, each time it changes. */
    void count(int unread);

    /** Said aloud by the computer's voice. */
    void say(String text);
}
