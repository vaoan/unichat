package app.unichat.login;

import app.unichat.api.CookieTxtResult;

import app.unichat.api.BrowserSession;

import app.unichat.api.SessionCookies;

import app.unichat.api.CookieSpec;

import app.unichat.support.I18n;
import app.unichat.support.Threads;
import app.unichat.model.Network;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Entry points for the cookie-based login sources (browser sessions, cookies.txt). */
public final class CookieLogin {
    private static final ExecutorService IO = Executors.newCachedThreadPool(Threads.daemon("cookie-login-io"));

    private CookieLogin() {}

    /** True for networks that log in with browser cookies. */
    public static boolean isCookieNetwork(Network network) {
        return CookieSpec.find(network).isPresent();
    }

    /**
     * Looks for existing sessions in Firefox and Chromium-family browsers on a daemon thread
     * (the macOS keychain prompt can block). Never fails: errors yield an empty contribution.
     */
    public static CompletableFuture<List<BrowserSession>> findBrowserSessions(Network network) {
        if (!isCookieNetwork(network)) return CompletableFuture.completedFuture(new ArrayList<>());
        return findBrowserSessions(CookieSpec.forNetwork(network));
    }

    /** Same, for the cookies a bridge asks for. */
    public static CompletableFuture<List<BrowserSession>> findBrowserSessions(CookieSpec spec) {
        return CompletableFuture.supplyAsync(() -> {
            List<BrowserSession> all = new ArrayList<>();
            try {
                all.addAll(FirefoxCookies.findSessions(spec));
            } catch (RuntimeException | LinkageError e) {
                // ignore: this source is simply unavailable
            }
            try {
                all.addAll(ChromiumCookies.findSessions(spec));
            } catch (RuntimeException | LinkageError e) {
                // ignore: this source is simply unavailable
            }
            return all;
        }, IO).exceptionally(e -> List.of());
    }

    /** Reads {@code file} as cookies.txt for {@code network}. Never throws. */
    public static CookieTxtResult fromCookieTxt(Path file, Network network) {
        if (!isCookieNetwork(network)) {
            return CookieTxtResult.error(I18n.t("login.cookies.notCookieNetwork"));
        }
        return fromCookieTxt(file, CookieSpec.forNetwork(network));
    }

    /** Same, for the cookies a bridge asks for. */
    public static CookieTxtResult fromCookieTxt(Path file, CookieSpec spec) {
        SessionCookies cookies;
        try {
            cookies = CookieTxt.read(file, spec, Instant.now());
        } catch (IOException | RuntimeException e) {
            return CookieTxtResult.error(I18n.t("login.cookies.unreadable"));
        }
        List<String> missing = spec.required().stream()
                .filter(n -> {
                    String v = cookies.values().get(n);
                    return v == null || v.isBlank();
                })
                .sorted()
                .toList();
        return missing.isEmpty() ? CookieTxtResult.ok(cookies) : CookieTxtResult.missing(missing);
    }
}
