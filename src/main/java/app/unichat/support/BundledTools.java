package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Command-line tools shipped inside the app's {@code app/server/} folder (gif2webp, whisper-cli). */
public final class BundledTools {
    private BundledTools() {}

    /**
     * {@code name} (".exe" added on Windows): {@code -D<property>} (development), the copy inside the app at
     * {@code app/server/<subdir>}, or one on the PATH; null when there's none.
     */
    public static @Nullable Path find(String property, @Nullable String subdir, String name) {
        String exe = Os.windows() ? name + ".exe" : name;
        String o = System.getProperty(property);
        if (o != null) return executable(o);
        Path f = appFile(subdir == null ? exe : subdir + "/" + exe);
        return f != null && Files.isExecutable(f) ? f : onPath(exe);
    }

    /**
     * Where a file shipped under {@code app/server/} is (Unichat.app/Contents/app/server on macOS, Unichat\\app\\server
     * on Windows), whether or not it's there; null when this isn't a packaged app.
     */
    public static @Nullable Path appFile(String relative) {
        String launcher = System.getProperty("jpackage.app-path");
        if (launcher == null) return null;
        Path l = Path.of(launcher);
        Path app = Os.windows() ? PathParts.parent(l).resolve("app") : PathParts.parent(l).resolveSibling("app");
        return app.resolve("server").resolve(relative);
    }

    /** {@code exe} (exact file name) in a PATH folder, or null. */
    public static @Nullable Path onPath(String exe) {
        return in(pathFolders(), exe);
    }

    /**
     * A program the person installed, {@code exe} as named: on the PATH, else in the usual folders, else in {@code more};
     * null when it's in none.
     */
    public static @Nullable Path installed(String exe, List<Path> more) {
        List<Path> all = new ArrayList<>(pathFolders());
        all.addAll(usualFolders());
        all.addAll(more);
        return in(all, exe);
    }

    /** {@link #installed(String, List)}, unless {@code -D<property>} is set: then that one only, or none if it isn't there. */
    public static @Nullable Path installed(String property, String exe, List<Path> more) {
        String o = System.getProperty(property);
        return o != null ? executable(o) : installed(exe, more);
    }

    /** {@code exe} (exact file name) in {@link #usualFolders()}, or null. */
    public static @Nullable Path inUsualFolders(String exe) {
        return in(usualFolders(), exe);
    }

    private static @Nullable Path executable(String file) {
        Path f = Path.of(file);
        return Files.isExecutable(f) ? f : null;
    }

    /** A Mac app opened from Finder doesn't get the shell's PATH: where Homebrew, pip, npm and the usual installers put programs. */
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "where Homebrew and the usual installers put programs, looked in when they aren't on the PATH")
    public static List<Path> usualFolders() {
        Path home = Path.of(System.getProperty("user.home"));
        if (Os.windows()) {
            String appData = System.getenv("APPDATA");
            return appData == null ? List.of(home.resolve(".local/bin")) : List.of(home.resolve(".local/bin"), Path.of(appData, "npm"));
        }
        return List.of(Path.of("/opt/homebrew/bin"), Path.of("/usr/local/bin"), home.resolve(".local/bin"),
                home.resolve(".npm-global/bin"), home.resolve(".claude/local"), home.resolve(".bun/bin"));
    }

    private static List<Path> pathFolders() {
        List<Path> out = new ArrayList<>();
        for (String d : System.getenv().getOrDefault("PATH", "").split(File.pathSeparator)) {
            if (!d.isBlank()) out.add(Path.of(d));
        }
        return out;
    }

    private static @Nullable Path in(List<Path> folders, String exe) {
        for (Path d : folders) {
            Path f = d.resolve(exe);
            if (Files.isExecutable(f)) return f;
        }
        return null;
    }
}
