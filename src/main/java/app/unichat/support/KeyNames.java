package app.unichat.support;

/** How this computer's keys are written on screen: ⌘ on a Mac, Ctrl everywhere else. */
public final class KeyNames {
    private KeyNames() {}

    /** {@code "K"}: "⌘K" on a Mac, "Ctrl+K" everywhere else. */
    public static String key(String key) {
        return (Os.mac() ? "⌘" : "Ctrl+") + key;
    }

    /** Text size: bigger, smaller, back to normal. */
    public static String zoomKeys() {
        return key("+") + " / " + key("−") + " / " + key("0");
    }
}
