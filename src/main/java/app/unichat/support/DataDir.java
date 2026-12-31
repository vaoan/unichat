package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;

/**
 * Where Unichat keeps its data: {@code -Dunichat.dataDir}, else the system's place for an app's own files. Asked without
 * loading {@code Settings}, whose one instance is fixed on the folder it first finds (a window alone moves to its own
 * folder before that).
 */
public final class DataDir {
    private DataDir() {}

    public static Path of() {
        return of(System.getProperty("unichat.dataDir"), System.getProperty("user.home"), Os.windows(), Os.mac(),
                System.getenv("APPDATA"), System.getenv("XDG_CONFIG_HOME"));
    }

    /** The same, from what the system says: the override, the home folder, which system, and its two variables. */
    static Path of(@Nullable String override, String home, boolean windows, boolean mac, @Nullable String appData, @Nullable String xdg) {
        if (override != null) return Path.of(override);
        if (windows) return Path.of(appData != null ? appData : home, "Unichat");
        if (mac) return Path.of(home, "Library", "Application Support", "Unichat");
        return Path.of(xdg != null ? xdg : home + "/.config", "unichat");
    }
}
