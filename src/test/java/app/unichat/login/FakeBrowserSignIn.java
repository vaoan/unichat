package app.unichat.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSession;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

/**
 * The person's browsers as a test gives them: the sessions found, the Chrome installed (a path or none), what Chrome
 * gives back once the test lets it, and what a cookies.txt holds. It records the files read and each Chrome cancelled;
 * no real browser is ever read or started.
 */
public final class FakeBrowserSignIn implements BrowserSignIn {
    public volatile List<BrowserSession> sessions = List.of();
    public volatile @Nullable Path chrome;
    /** Chrome on this computer, for any network. */
    public volatile @Nullable Path installed;
    public volatile @Nullable Map<String, String> chromeAnswer;
    public volatile CookieTxtResult cookieTxt = CookieTxtResult.error("nothing scripted");
    public volatile List<Network> cookieNetworks = List.of(Network.INSTAGRAM, Network.MESSENGER, Network.X, Network.LINKEDIN, Network.GOOGLE_MESSAGES);
    /** Runs as Chrome is made ready, before it starts: a test leaves the sign-in there. */
    public volatile Runnable onChrome = () -> { };
    private final java.util.concurrent.atomic.AtomicInteger chromeRuns = new java.util.concurrent.atomic.AtomicInteger();
    private final List<Path> readFiles = new CopyOnWriteArrayList<>();
    private final CountDownLatch chromeLetGo = new CountDownLatch(1);
    private final java.util.concurrent.atomic.AtomicInteger chromeCancelled = new java.util.concurrent.atomic.AtomicInteger();

    /** The files read as cookies.txt, in order. */
    public List<Path> readFiles() { return List.copyOf(readFiles); }

    /** How many times Chrome was started. */
    public int chromeRuns() { return chromeRuns.get(); }

    /** How many Chrome sign-ins were cancelled. */
    public int chromeCancelled() { return chromeCancelled.get(); }

    /** Chrome gives {@link #chromeAnswer} now (it waits for this, or for being cancelled). */
    public void letChromeAnswer() { chromeLetGo.countDown(); }

    @Override public boolean isCookieNetwork(Network n) { return cookieNetworks.contains(n); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(Network n) { return CompletableFuture.completedFuture(sessions); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(CookieSpec spec) { return CompletableFuture.completedFuture(sessions); }

    @Override
    public CookieTxtResult fromCookieTxt(Path file, Network n) {
        readFiles.add(file);
        return cookieTxt;
    }

    @Override
    public CookieTxtResult fromCookieTxt(Path file, CookieSpec spec) {
        readFiles.add(file);
        return cookieTxt;
    }

    @Override public @Nullable Path chromeFor(Network n) { return chrome; }

    @Override public @Nullable Path installedChrome() { return installed; }

    @Override
    public ChromeRun chrome(Network n, BridgeSignIn.CookieParams params, Path chromePath) {
        onChrome.run();
        return new ChromeRun() {
            private volatile boolean cancelled;

            @Override
            public @Nullable Map<String, String> run() throws InterruptedException {
                chromeRuns.incrementAndGet();
                chromeLetGo.await(); // until the test lets it answer, or it is cancelled
                return cancelled ? null : chromeAnswer;
            }

            @Override
            public void cancel() {
                cancelled = true;
                chromeCancelled.incrementAndGet();
                chromeLetGo.countDown();
            }
        };
    }
}
