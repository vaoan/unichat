package app.unichat.ui;

import app.unichat.support.KeyNames;

/** How shortcuts are written on screen: the core's names for this computer's keys ({@link KeyNames}). */
public final class Shortcuts {
    private Shortcuts() {}

    /** {@code "K"}: "⌘K" on a Mac, "Ctrl+K" everywhere else. */
    public static String key(String key) {
        return KeyNames.key(key);
    }

    /** Text size: bigger, smaller, back to normal. */
    public static String zoomKeys() {
        return KeyNames.zoomKeys();
    }
}
