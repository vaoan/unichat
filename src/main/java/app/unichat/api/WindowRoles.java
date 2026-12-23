package app.unichat.api;

/**
 * Everything the core serves one window that is that window's own: its place ({@link WindowState}), what it shows
 * around its list ({@link Bars}) and its settings ({@link SettingsPages}).
 */
public record WindowRoles(WindowState place, Bars bars, SettingsPages settings) {
    /** The same roles, the window's place kept in {@code p} instead (a test's window of its own). */
    public WindowRoles withPlace(WindowState p) {
        return new WindowRoles(p, bars, settings);
    }
}
