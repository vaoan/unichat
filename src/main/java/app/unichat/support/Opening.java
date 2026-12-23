package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Opening a file with the system's app for it, or a folder in Finder / Explorer, through AWT's own thread (called from
 * the thread a download finished on, it did nothing at all on macOS). The core's, so any window's "open" reaches the
 * computer the core runs on.
 */
public final class Opening {
    /** How a path is opened; tests put a recorder here. Runs on AWT's thread. */
    @FunctionalInterface
    public interface Opener {
        void open(Path path) throws Exception; // NOPMD: SignatureDeclareThrowsException, a callback: a test's recorder or the system, failing as they do
    }

    private static volatile Opener opener = Opening::systemOpen; // a seam tests swap

    private Opening() {}

    /** How paths are opened now. */
    public static Opener opener() { return opener; }

    /** Paths are opened with {@code o} from now (a test's recorder, then the one before). */
    public static void openWith(Opener o) { opener = o; }

    /** Opens {@code file} with the system's app for it; {@code failed} (on AWT's thread) when there's no way. */
    public static void file(Path file, Runnable failed) {
        java.awt.EventQueue.invokeLater(() -> {
            try {
                opener.open(file);
            } catch (Exception e) {
                failed.run();
            }
        });
    }

    /** Shows {@code folder} in Finder / Explorer, made first if it's missing; {@code failed} when it can't. */
    public static void folder(Path folder, Runnable failed) {
        java.awt.EventQueue.invokeLater(() -> {
            try {
                Files.createDirectories(folder);
                opener.open(folder);
            } catch (Exception e) {
                failed.run();
            }
        });
    }

    /** AWT's Desktop; where it can't (it isn't supported), the system's own command: open, start, xdg-open. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the system's opener with one absolute path of ours (it starts with / or a drive, so it can't pass for an option), as a list, no shell")
    private static void systemOpen(Path path) throws IOException {
        if (java.awt.Desktop.isDesktopSupported() && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
            java.awt.Desktop.getDesktop().open(path.toFile());
            return;
        }
        String f = path.toString();
        List<String> cmd = Os.mac() ? List.of("open", f)
                : Os.windows() ? List.of("rundll32", "url.dll,FileProtocolHandler", f)
                : List.of("xdg-open", f);
        new ProcessBuilder(cmd).start();
    }
}
