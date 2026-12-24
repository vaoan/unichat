package app.unichat.api;

/**
 * Everything the core serves one window that is that window's own: its place ({@link WindowState}), what it shows
 * around its list ({@link Bars}) and the list itself ({@link ChatList}).
 */
public record WindowRoles(WindowState place, Bars bars, ChatList list) {}
