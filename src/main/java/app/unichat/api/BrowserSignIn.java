package app.unichat.api;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Signing in to a network with what the person's browsers already have: their sessions, a cookies.txt, or Chrome. */
public interface BrowserSignIn {
    /** Chrome signing in, until it has what the bridge asked for. */
    interface ChromeRun {
        /** Blocking until the person signs in (the values, by id) or closes it (null). */
        @Nullable Map<String, String> run() throws IOException, InterruptedException;

        void cancel();
    }

    /** No browser to read: until the app sets the real one, and in tests. */
    BrowserSignIn NONE = new BrowserSignIn() {
        @Override public boolean isCookieNetwork(Network n) { return false; }
        @Override public CompletableFuture<List<BrowserSession>> findSessions(Network n) { return CompletableFuture.completedFuture(List.of()); }
        @Override public CompletableFuture<List<BrowserSession>> findSessions(CookieSpec spec) { return CompletableFuture.completedFuture(List.of()); }
        @Override public CookieTxtResult fromCookieTxt(Path file, Network n) { return CookieTxtResult.error("no browser sign-in"); }
        @Override public CookieTxtResult fromCookieTxt(Path file, CookieSpec spec) { return CookieTxtResult.error("no browser sign-in"); }
        @Override public @Nullable Path chromeFor(Network n) { return null; }
        @Override public @Nullable Path installedChrome() { return null; }
        @Override public ChromeRun chrome(Network n, BridgeSignIn.CookieParams params, Path chrome) {
            return new ChromeRun() {
                @Override public @Nullable Map<String, String> run() { return null; }
                @Override public void cancel() { /* nothing running */ }
            };
        }
    };

    /** Whether {@code n} signs in with browser cookies. */
    boolean isCookieNetwork(Network n);

    /** The sessions the person's browsers have for {@code n}; never fails (none where it can't look). */
    CompletableFuture<List<BrowserSession>> findSessions(Network n);

    /** Same, for the cookies a bridge asks for. */
    CompletableFuture<List<BrowserSession>> findSessions(CookieSpec spec);

    /** Reads {@code file} as cookies.txt for {@code n}. Never throws. */
    CookieTxtResult fromCookieTxt(Path file, Network n);

    /** Same, for the cookies a bridge asks for. */
    CookieTxtResult fromCookieTxt(Path file, CookieSpec spec);

    /** Chrome, for signing in to {@code n} where it helps; null where it doesn't or there's none. */
    @Nullable Path chromeFor(Network n);

    /** Chrome on this computer, for signing in to any network where the window can't open the site itself; null if none. */
    @Nullable Path installedChrome();

    /** Chrome signing in to {@code n} as the bridge's cookie step asks, in a profile of its own. */
    ChromeRun chrome(Network n, BridgeSignIn.CookieParams params, Path chrome);
}
