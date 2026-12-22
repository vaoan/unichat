package app.unichat.support;

/** A count as a badge shows it: on the chat list, the tray's icon and the menu bar alike. */
public final class Counts {
    private Counts() { }

    /** "7", or "99+" past 99. */
    public static String badge(long count) {
        return count > 99 ? "99+" : Long.toString(count);
    }
}
