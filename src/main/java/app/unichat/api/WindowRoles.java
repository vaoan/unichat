package app.unichat.api;

/**
 * Everything the core serves one window that is that window's own: its place ({@link WindowState}) and what it shows
 * around its list ({@link Bars}).
 */
public record WindowRoles(WindowState place, Bars bars) {}
