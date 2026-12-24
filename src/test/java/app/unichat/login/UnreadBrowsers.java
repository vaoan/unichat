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
import java.util.concurrent.CompletableFuture;

/**
 * The real browser sign-in for everything that isn't the person's (which networks sign in with cookies, a cookies.txt a
 * test hands it), but no browser of theirs: no session found, no Chrome. Every test's core has it ({@code RealCoreRoles}).
 */
public final class UnreadBrowsers implements BrowserSignIn {
    public static final UnreadBrowsers ROLE = new UnreadBrowsers();

    private UnreadBrowsers() {}

    @Override public boolean isCookieNetwork(Network n) { return BrowserSignIns.ROLE.isCookieNetwork(n); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(Network n) { return CompletableFuture.completedFuture(List.of()); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(CookieSpec spec) { return CompletableFuture.completedFuture(List.of()); }

    @Override public CookieTxtResult fromCookieTxt(Path file, Network n) { return BrowserSignIns.ROLE.fromCookieTxt(file, n); }

    @Override public CookieTxtResult fromCookieTxt(Path file, CookieSpec spec) { return BrowserSignIns.ROLE.fromCookieTxt(file, spec); }

    @Override public @Nullable Path chromeFor(Network n) { return null; }

    @Override public @Nullable Path installedChrome() { return null; }

    @Override public ChromeRun chrome(Network n, BridgeSignIn.CookieParams params, Path chrome) { return NONE.chrome(n, params, chrome); }
}
