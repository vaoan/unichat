package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;

/**
 * The person's storage account as the window reaches it: connecting one (typed, or signed in in the browser), what goes
 * up, and disconnecting. Its secret stays on the core's side: the window gets the service and who.
 */
@CoreOnly
public interface CloudAccounts {
    /** The account connected here: the service and the login to show (pCloud's and Dropbox's: the email). */
    record Connected(CloudService service, String user) {}

    /** The account connected here, or null. */
    @Nullable Connected saved();

    /** Disconnected here: what's in the account and the rest on this computer stay. */
    void forget();

    /** Whether the settings go up. */
    boolean settings();

    void setSettings(boolean on);

    /** Whether what chats save goes up. */
    boolean media();

    void setMedia(boolean on);

    /** Tries the login and, if the account answers, keeps it here; fails with why it didn't. */
    CompletableFuture<Connected> connect(CloudService service, String url, String user, String secret);

    /**
     * Signs in in the browser (pCloud, Dropbox; {@code key} the app's), tells {@code trying} once it's back, then connects
     * as {@link #connect} does. Cancelling it stops waiting for the browser.
     *
     * @throws IOException the port the browser comes back to is busy
     * @throws IllegalArgumentException a service not signed in through the browser
     */
    CompletableFuture<Connected> signIn(CloudService service, String key, Consumer<URI> browser, Runnable trying) throws IOException;

    /** The app's key used to sign in to {@code service} (Unichat's own, or the person's): empty without one. */
    String appKey(CloudService service);

    /** Where the browser comes back to, for the app's settings at the service: empty for those typed. */
    String redirect(CloudService service);

    /** The page where the person makes their own app, or null where the help says it. */
    @Nullable String keyPage(CloudService service);

    /** The port the browser comes back to. */
    int port();

    CloudAccounts NONE = new CloudAccounts() {
        @Override public @Nullable Connected saved() { return null; }
        @Override public void forget() { /* nothing kept */ }
        @Override public boolean settings() { return false; }
        @Override public void setSettings(boolean on) { /* nothing goes up */ }
        @Override public boolean media() { return false; }
        @Override public void setMedia(boolean on) { /* nothing goes up */ }
        @Override public CompletableFuture<Connected> connect(CloudService service, String url, String user, String secret) {
            return CompletableFuture.failedFuture(new IOException("no cloud"));
        }
        @Override public CompletableFuture<Connected> signIn(CloudService service, String key, Consumer<URI> browser, Runnable trying)
                throws IOException {
            throw new IOException("no cloud");
        }
        @Override public String appKey(CloudService service) { return ""; }
        @Override public String redirect(CloudService service) { return ""; }
        @Override public @Nullable String keyPage(CloudService service) { return null; }
        @Override public int port() { return 0; }
    };
}
