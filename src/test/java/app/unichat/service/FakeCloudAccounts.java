package app.unichat.service;

import app.unichat.api.CloudAccounts;
import app.unichat.api.CloudService;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The person's cloud account as the test wants it: connecting answers what it's told ({@link #answer}), each try kept
 * ("service url user secret"); the browser sign-in opens {@link #SIGN_IN} and waits for {@link #browserBack}, or finds its
 * port busy. Unichat has app keys only when given ({@link #appKeys}); else the person's, as typed.
 */
public final class FakeCloudAccounts implements CloudAccounts {
    public static final URI SIGN_IN = URI.create("https://signin.example/authorize");
    public static final String KEY_PAGE = "https://keys.example/apps";
    private final List<String> tries = new CopyOnWriteArrayList<>();
    private volatile @Nullable Connected saved;
    private volatile boolean settings = true;
    private volatile boolean media;
    private volatile boolean appKeys;
    private volatile boolean portBusy;
    private volatile CompletableFuture<Connected> answer = new CompletableFuture<>();
    private volatile @Nullable Runnable trying;

    /** Each try to connect, as "service url user secret". */
    public List<String> tries() { return tries; }

    /** Connecting answers {@code a} (or fails with {@code why}) from now. */
    public void answer(CompletableFuture<Connected> a) { answer = a; }

    /** The account connected here is {@code a} from now. */
    public void saved(@Nullable Connected a) { saved = a; }

    /** Unichat has its own app keys from now. */
    public void appKeys(boolean have) { appKeys = have; }

    /** The browser's port is busy from now. */
    public void portBusy(boolean busy) { portBusy = busy; }

    /** The browser came back: "trying" is told. */
    public void browserBack() {
        Runnable t = trying;
        if (t != null) t.run();
    }

    @Override public @Nullable Connected saved() { return saved; }

    @Override public void forget() { saved = null; }

    @Override public boolean settings() { return settings; }

    @Override public void setSettings(boolean on) { settings = on; }

    @Override public boolean media() { return media; }

    @Override public void setMedia(boolean on) { media = on; }

    @Override public CompletableFuture<Connected> connect(CloudService service, String url, String user, String secret) {
        tries.add(service + " " + url + " " + user + " " + secret);
        return answer.thenApply(a -> {
            saved = a;
            return a;
        });
    }

    @Override public CompletableFuture<Connected> signIn(CloudService service, String key, Consumer<URI> browser, Runnable whenBack)
            throws IOException {
        if (portBusy) throw new IOException("port busy");
        tries.add(service + " key " + key);
        trying = whenBack;
        browser.accept(SIGN_IN);
        return answer.thenApply(a -> {
            saved = a;
            return a;
        });
    }

    @Override public String appKey(CloudService service) {
        if (appKeys) return "unichat-key";
        return app.unichat.api.Core.preferences().getString(service == CloudService.PCLOUD ? "cloud.pcloudClientId" : "cloud.dropboxAppKey", "");
    }

    @Override public String redirect(CloudService service) { return "http://127.0.0.1:" + port() + "/back"; }

    @Override public @Nullable String keyPage(CloudService service) { return service == CloudService.DROPBOX ? KEY_PAGE : null; }

    @Override public int port() { return 53682; }
}
