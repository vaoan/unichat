package app.unichat.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSession;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.model.Network;
import app.unichat.settings.Settings;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** The window's browser sign-in: {@link CookieLogin} and {@link ChromeLogin}, Chrome's profile in the cache. */
public final class BrowserSignIns implements BrowserSignIn {
    public static final BrowserSignIns ROLE = new BrowserSignIns();

    private BrowserSignIns() {}

    @Override public boolean isCookieNetwork(Network n) { return CookieLogin.isCookieNetwork(n); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(Network n) { return CookieLogin.findBrowserSessions(n); }

    @Override public CompletableFuture<List<BrowserSession>> findSessions(CookieSpec spec) { return CookieLogin.findBrowserSessions(spec); }

    @Override public CookieTxtResult fromCookieTxt(Path file, Network n) { return CookieLogin.fromCookieTxt(file, n); }

    @Override public CookieTxtResult fromCookieTxt(Path file, CookieSpec spec) { return CookieLogin.fromCookieTxt(file, spec); }

    @Override public @Nullable Path chromeFor(Network n) { return ChromeLogin.usefulFor(n) ? ChromeLogin.findChrome() : null; }

    @Override public @Nullable Path installedChrome() { return ChromeLogin.findChrome(); }

    @Override
    public ChromeRun chrome(Network n, BridgeSignIn.CookieParams params, Path chrome) {
        return new ChromeLogin(n, params, chrome, Settings.get().cacheDir().resolve("login-chrome"));
    }
}
