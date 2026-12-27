package app.unichat.api;

/**
 * Everything the core serves one window that is that window's own: its place ({@link WindowState}), what it shows
 * around its list ({@link Bars}), the list itself ({@link ChatList}), its settings ({@link SettingsPages}), how it
 * looks ({@link Appearance}), its sign-in ({@link SignIns}), its new chat ({@link NewChat}), its "Load older chats" ({@link LoadOlderChats}),
 * its commands ({@link Commands}: the command bar, and what a key's action does in the core), its open chat ({@link Timeline}),
 * its message box ({@link MessageBox}), its AI around it ({@link Writing}), its forwards ({@link Forwards}) and its emoji,
 * stickers and GIFs ({@link Picks}).
 */
public record WindowRoles(WindowState place, Bars bars, ChatList list, SettingsPages settings, Appearance look,
        SignIns signIns, NewChat newChat, LoadOlderChats older, Commands commands, Timeline timeline, MessageBox messageBox,
        Writing writing, Forwards forwards, Picks picks) {
    /** The same roles, the window's place kept in {@code p} instead (a test's window of its own). */
    public WindowRoles withPlace(WindowState p) {
        return new WindowRoles(p, bars, list, settings, look, signIns, newChat, older, commands, timeline, messageBox, writing, forwards, picks);
    }
}
