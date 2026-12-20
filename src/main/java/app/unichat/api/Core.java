package app.unichat.api;

/**
 * The core's roles the window uses, set once at startup by the app (or a test) before any window is built; each is a
 * harmless {@code NONE} until then.
 */
public final class Core {
    private static volatile AppUpdates updates = AppUpdates.NONE;
    private static volatile ImageProtection protection = ImageProtection.NONE;

    private Core() {}

    public static AppUpdates updates() { return updates; }

    public static void use(AppUpdates u) { updates = u; }

    public static ImageProtection protection() { return protection; }

    public static void use(ImageProtection p) { protection = p; }
}
