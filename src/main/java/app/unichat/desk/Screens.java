package app.unichat.desk;

import app.unichat.support.ScreenAway;

/** Who says the screen is locked or asleep, by the system: the core's, which knows it with or without a window. */
public final class Screens {
    private Screens() {}

    /**
     * The menu-bar helper on macOS, a message-only window on Windows, nobody where there's no way to know.
     */
    public static ScreenAway away(boolean mac, boolean windows) {
        if (mac) return new MacScreen();
        if (windows) return new WindowsScreen();
        return ScreenAway.none();
    }
}
