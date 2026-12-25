package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * Signing in, the core's whether or not a session runs: served always, so a window (or none) finds a core that waits
 * for a sign-in, and one that just signed out waits for the next. Signed in, the core serves the session's roles.
 */
public interface Welcome {
    /** What a sign-in started. */
    record Started(boolean signedIn) {}

    /** No core: nobody signs in. */
    Welcome NONE = new Welcome() {
        @Override public boolean signedIn() { return false; }

        @Override public boolean localAvailable() { return false; }

        @Override public CompletableFuture<Started> login(String server, String user, String password) { return none(); }

        @Override public CompletableFuture<Started> useLocal(Consumer<String> progress) { return none(); }

        @Override public CompletableFuture<Started> demo() { return none(); }

        @Override public void onSignedIn(@Nullable Runnable l) { /* nothing signs in */ }

        @Override public void onSignedOut(@Nullable Runnable l) { /* nothing signs out */ }

        @Override public void quit() { /* nothing to end */ }

        @Override public String helpAddress() { return ""; }

        private CompletableFuture<Started> none() { return CompletableFuture.failedFuture(new IllegalStateException("No core")); }
    };

    boolean signedIn();

    /** Whether this computer can run Unichat's own server (the recommended way). */
    boolean localAvailable();

    /** Signs in to the person's own Matrix server; fails with what went wrong. */
    CompletableFuture<Started> login(String server, String user, String password);

    /** Installs and starts the server on this computer if needed, then signs in to it, saying what it's doing. */
    CompletableFuture<Started> useLocal(Consumer<String> progress);

    /** Opens the offline demo. */
    CompletableFuture<Started> demo();

    /** Hears each sign-in; null stops. */
    void onSignedIn(@Nullable Runnable l);

    /** Hears each sign-out; null stops. */
    void onSignedOut(@Nullable Runnable l);

    /**
     * Ends the whole Unichat ("Salir" in a window): the core, and with it every window. Closing a window ends only that
     * window; this is the one way a window ends the core.
     */
    void quit();

    /** The page that helps someone with no server of their own, which the first screen links to. */
    String helpAddress();
}
