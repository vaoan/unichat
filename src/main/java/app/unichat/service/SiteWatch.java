package app.unichat.service;

import app.unichat.api.BridgeCookies;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.CookieSpec;
import app.unichat.api.DiscordToken;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * What a window's own site ({@link SignIns.Embed}) has shown so far, and when it's enough: every cookie the spec asks
 * for, Discord's token, or what a bridge's pages send. A page signed in that never shows its headers is waited for
 * {@link #HEADER_WAIT_MS}, then done without them where the bridge manages (the core's timer, {@link Later}). Each ask
 * of the site ({@code Embed.asked}) starts again; values are handed once, and never logged.
 */
public final class SiteWatch {
    /** How long a signed-in page is given to show its headers before the fallbacks are taken. */
    public static final long HEADER_WAIT_MS = 8_000;
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();

    private final Later later;
    private final Consumer<Map<String, String>> captured;
    /** The ask watched, whether it's done, and while signed in without headers the fallback and its wait. Guarded by this. */
    private int ask = -1;
    private boolean done;
    private @Nullable Map<String, String> fallback;
    private @Nullable Runnable waiting;

    /** {@code captured} hears what the site gave, once per ask. */
    public SiteWatch(Later later, Consumer<Map<String, String>> captured) {
        this.later = later;
        this.captured = captured;
    }

    /** {@code embed}'s site as it is now; true once it has given what the sign-in needs. */
    public boolean seen(SignIns.Embed embed, SignIns.Seen seen) {
        Map<String, String> values;
        synchronized (this) {
            if (embed.asked() != ask) {
                stopWaiting();
                ask = embed.asked();
                done = false;
            }
            if (done) return true;
            values = switch (embed.mode()) {
                case COOKIES -> cookies(embed.spec(), seen);
                case TOKEN -> token(seen);
                case CAPTURE -> capture(embed, seen);
            };
            if (values == null) return false;
            done = true;
            stopWaiting();
        }
        captured.accept(values);
        return true;
    }

    /** The sign-in ended: no wait goes on. */
    public synchronized void stop() {
        stopWaiting();
    }

    /** Discord's token, only from its own app once signed in: a page elsewhere could hand over a stranger's. */
    private static @Nullable Map<String, String> token(SignIns.Seen seen) {
        String returned = seen.script();
        return DiscordToken.signedIn(seen.location()) && returned != null && DiscordToken.isToken(returned)
                ? Map.of(SignIns.Embed.TOKEN, returned) : null;
    }

    private static @Nullable Map<String, String> cookies(CookieSpec spec, SignIns.Seen seen) {
        Map<String, String> byName = new HashMap<>();
        for (SignIns.SiteCookie c : seen.cookies()) if (spec.isForNetwork(c.domain())) byName.put(c.name(), c.value());
        SessionCookies s = spec.select(byName);
        return s.complete() ? s.values() : null;
    }

    /** What the bridge's pages sent, once signed in; managing without the headers after a wait. Under this. */
    private @Nullable Map<String, String> capture(SignIns.Embed embed, SignIns.Seen seen) {
        BridgeSignIn.CookieParams params = embed.params();
        String script = seen.script();
        if (params == null || script == null) return null; // the page isn't ready
        String domain = BridgeCookies.cookieDomain(params);
        Map<String, String> cookies = new LinkedHashMap<>();
        for (SignIns.SiteCookie c : seen.cookies()) if (BridgeCookies.belongs(c.domain(), domain)) cookies.put(c.name(), c.value());
        if (!BridgeCookies.signedIn(embed.network(), cookies)) return null;
        // Headers only from the bridge's own site's pages: another site's could fill the script's answer with its own.
        Map<String, String> headers = BridgeCookies.belongs(host(seen.location()), domain) ? headers(script) : Map.of();
        Map<String, String> values = BridgeCookies.captured(params, seen.location(), cookies, headers);
        if (values != null) return values;
        // Signed in, but the page isn't showing its headers: give it a moment, then manage without them if that's possible.
        Map<String, String> without = BridgeCookies.captured(params, seen.location(), cookies, headers,
                BridgeCookies.headerFallbacks(embed.network(), params));
        if (without == null) {
            stopWaiting();
            return null;
        }
        fallback = without;
        if (waiting == null) {
            int at = ask;
            waiting = later.after(HEADER_WAIT_MS, () -> gaveUp(at));
        }
        return null;
    }

    /** The wait for ask {@code at}'s headers is over: its fallback goes, unless it's done, asked again or no longer there. */
    private void gaveUp(int at) {
        Map<String, String> values;
        synchronized (this) {
            values = fallback;
            if (at != ask || done || values == null) return;
            done = true;
            waiting = null;
            fallback = null;
        }
        captured.accept(values);
    }

    private void stopWaiting() {
        Runnable w = waiting;
        if (w != null) w.run();
        waiting = null;
        fallback = null;
    }

    private static @Nullable String host(@Nullable String location) {
        if (location == null) return null;
        try {
            return java.net.URI.create(location).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private static Map<String, String> headers(String json) {
        Map<String, String> out = new HashMap<>();
        try {
            JSON.readTree(json).properties().forEach(e -> out.put(e.getKey(), e.getValue().asText()));
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            return out; // never the contents: these are credentials
        }
        return out;
    }
}
