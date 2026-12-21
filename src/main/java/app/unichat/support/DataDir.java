package app.unichat.support;

import java.nio.file.Path;

/**
 * Where Unichat keeps its data: {@code -Dunichat.dataDir}, else the system's place for an app's own files. Asked without
 * loading {@code Settings}, whose one instance is fixed on the folder it first finds (a window alone moves to its own
 * folder before that).
 */
public final class DataDir {
    private DataDir() {}

    public static Path of() {
        String override = System.getProperty("unichat.dataDir");
        if (override != null) return Path.of(override);
        String home = System.getProperty("user.home");
        if (Os.windows()) {
            String appData = System.getenv("APPDATA");
            return Path.of(appData != null ? appData : home, "Unichat");
        }
        if (Os.mac()) return Path.of(home, "Library", "Application Support", "Unichat");
        String xdg = System.getenv("XDG_CONFIG_HOME");
        return Path.of(xdg != null ? xdg : home + "/.config", "unichat");
    }
}
