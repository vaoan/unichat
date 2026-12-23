package app.unichat.ui;

import org.jspecify.annotations.Nullable;

/** The person's web browser, and the system's file manager. */
public final class Browser {
    private Browser() {}

    /** The address, if it's a web page ({@code support/Opening.webAddress}). */
    static java.util.Optional<java.net.URI> web(@Nullable String url) {
        return app.unichat.support.Opening.webAddress(url);
    }

    /** Every external link goes through here: only web pages, through AWT's own thread ({@code support/Opening.web}). */
    public static void open(String url) {
        app.unichat.support.Opening.web(url);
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
