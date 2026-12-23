package app.unichat.api;

/**
 * Everything the core serves one window that is that window's own: its place ({@link WindowState}), what it shows
 * around its list ({@link Bars}) and its sign-in ({@link SignIns}).
 */
public record WindowRoles(WindowState place, Bars bars, SignIns signIns) {}
