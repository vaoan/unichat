package app.unichat.support;

import org.jspecify.annotations.Nullable;
import java.util.Set;
import java.util.Optional;
import java.util.Locale;
import java.net.URISyntaxException;
import java.net.URI;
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

    /** How a web address is opened; tests put a recorder here. Runs on AWT's thread. */
    @FunctionalInterface
    public interface Browser {
        void browse(URI address) throws Exception; // NOPMD: SignatureDeclareThrowsException, a callback: a test's recorder or the system, failing as they do
    }

    private static final Set<String> WEB = Set.of("http", "https");
    private static volatile Browser browser = address -> java.awt.Desktop.getDesktop().browse(address); // a seam tests swap

    /** How web addresses are opened now. */
    public static Browser browser() { return browser; }

    /** Web addresses are opened with {@code b} from now (a test's recorder, then the one before). */
    public static void browseWith(Browser b) { browser = b; }

    /**
     * The address, if it's a web page: http or https, with a host. Links come from messages anyone sends, and the system
     * hands other schemes to whatever claims them ({@code file:} runs a program, {@code smb:} sends the Windows password's
     * hash, {@code ms-msdt:} was a remote-code hole), so nothing else ever leaves Unichat.
     */
    public static Optional<URI> webAddress(@Nullable String url) {
        if (url == null) return Optional.empty();
        try {
            URI uri = new URI(url.strip());
            String scheme = uri.getScheme();
            boolean ok = scheme != null && WEB.contains(scheme.toLowerCase(Locale.ROOT)) && uri.getHost() != null;
            return ok ? Optional.of(uri) : Optional.empty();
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }

    /**
     * Opens {@code url} in the person's browser, on the computer the core runs on, if it's a web page ({@link #webAddress});
     * nothing else, and nothing when there's no browser: the address must also be on screen.
     */
    public static void web(@Nullable String url) {
        webAddress(url).ifPresent(uri -> java.awt.EventQueue.invokeLater(() -> {
            try {
                browser.browse(uri);
            } catch (Exception ignored) {
                // See above.
            }
        }));
    }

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
        new ProcessBuilder(openCommand(path)).start();
    }

    /** The system's own command that opens {@code path}: open, the shell's file handler, xdg-open. */
    static List<String> openCommand(Path path) {
        String f = path.toString();
        return Os.mac() ? List.of("open", f)
                : Os.windows() ? List.of("rundll32", "url.dll,FileProtocolHandler", f)
                : List.of("xdg-open", f);
    }
}
