package app.unichat.ui;

import org.jspecify.annotations.Nullable;

/** The person's web browser, and the system's file manager. */
public final class Browser {
    private static final java.util.Set<String> WEB = java.util.Set.of("http", "https");

    private Browser() {}

    /**
     * The address, if it's a web page: http or https, with a host. Links come from messages anyone sends, and the system hands
     * other schemes to whatever claims them ({@code file:} runs a program, {@code smb:} sends the Windows password's hash,
     * {@code ms-msdt:} was a remote-code hole), so nothing else ever leaves Unichat.
     */
    static java.util.Optional<java.net.URI> web(@Nullable String url) {
        if (url == null) return java.util.Optional.empty();
        try {
            java.net.URI uri = new java.net.URI(url.strip());
            String scheme = uri.getScheme();
            boolean ok = scheme != null && WEB.contains(scheme.toLowerCase(java.util.Locale.ROOT)) && uri.getHost() != null;
            return ok ? java.util.Optional.of(uri) : java.util.Optional.empty();
        } catch (java.net.URISyntaxException e) {
            return java.util.Optional.empty();
        }
    }

    /**
     * Every external link goes through here (only web pages, see {@link #web}). Through AWT's own thread (mistakes.md). No
     * browser, or an address refused: nothing happens, so the address must also be on screen.
     */
    public static void open(String url) {
        web(url).ifPresent(uri -> java.awt.EventQueue.invokeLater(() -> {
            try {
                java.awt.Desktop.getDesktop().browse(uri);
            } catch (Exception ignored) {
                // See above.
            }
        }));
    }

    /** Opens {@code file} with the system's app for it ({@code support/Opening}); {@code failed} on the FX thread. */
    public static void openFile(java.nio.file.Path file, Runnable failed) {
        app.unichat.support.Opening.file(file, () -> javafx.application.Platform.runLater(failed));
    }

    /** Shows {@code folder} in Finder / Explorer (made if missing); {@code failed} on the FX thread. */
    public static void openFolder(java.nio.file.Path folder, Runnable failed) {
        app.unichat.support.Opening.folder(folder, () -> javafx.application.Platform.runLater(failed));
    }
}
