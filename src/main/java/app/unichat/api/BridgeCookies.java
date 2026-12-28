package app.unichat.api;


import app.unichat.model.Network;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.net.URI;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;

/**
 * Bridges a "cookies" login step to Unichat's cookie sources (browser session, in-app window, cookies.txt): the
 * bridge lists the fields it needs and where each comes from; this turns that into a {@link CookieSpec} and the
 * found cookies back into the bridge's field ids. Pure logic, tested.
 */
public final class BridgeCookies {
    /** mautrix-linkedin's own browser ({@code linkedingo.UserAgent}): checked against its source on every version bump. */
    private static final String LINKEDIN_BROWSER =
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36";

    private BridgeCookies() {}

    /**
     * What a cookie network's bot needs, as a bridge's cookie step would ask it: its sign-in page, and each required
     * cookie on the network's first domain. For Chrome, on the networks signed in through the bot.
     */
    public static BridgeSignIn.CookieParams paramsFor(Network n, CookieSpec spec) {
        String domain = spec.domains().stream().sorted().findFirst().orElse("");
        java.util.List<BridgeSignIn.CookieField> fields = spec.required().stream().sorted()
                .map(name -> new BridgeSignIn.CookieField(name, true, java.util.List.of(new BridgeSignIn.Source("cookie", name, domain)))).toList();
        return new BridgeSignIn.CookieParams(LoginUrls.startUrl(n), null, fields, null, null);
    }

    /**
     * True when every required field can come from a cookie. Other sources (request headers, local storage,
     * request bodies) need a browser-level capture Unichat doesn't have; those logins use the bot chat instead.
     */
    public static boolean canCollect(BridgeSignIn.@Nullable CookieParams p) {
        if (p == null || p.fields().isEmpty()) return false;
        for (BridgeSignIn.CookieField f : p.fields()) {
            if (f.required() && cookieSource(f) == null) return false;
        }
        return true;
    }

    /**
     * True when it takes the login window, watching the page's own requests: some field wants a request header (LinkedIn
     * wants Cookie, X-LI-Track and X-LI-Page-Instance), which no browser profile or cookies.txt holds.
     */
    public static boolean needsWindowCapture(BridgeSignIn.@Nullable CookieParams p) {
        if (p == null || p.fields().isEmpty() || canCollect(p)) return false;
        for (BridgeSignIn.CookieField f : p.fields()) {
            if (f.required() && cookieSource(f) == null && headerSource(f) == null) return false;
        }
        return true;
    }

    /** The request headers to watch for, lower case; the Cookie header is built from the cookies instead. */
    public static Set<String> headersToWatch(BridgeSignIn.CookieParams p) {
        Set<String> out = new LinkedHashSet<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            BridgeSignIn.Source s = headerSource(f);
            if (s != null && !isCookieHeader(s)) out.add(s.name().toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /** The domain whose cookies make up the Cookie header. */
    public static String cookieDomain(BridgeSignIn.CookieParams p) {
        for (BridgeSignIn.CookieField f : p.fields()) {
            BridgeSignIn.Source s = headerSource(f);
            String domain = s == null || !isCookieHeader(s) ? null : s.cookieDomain();
            if (domain != null) return stripDots(domain);
        }
        String h = host(p.url());
        return h == null ? "" : stripDots(h);
    }

    /** Whether a cookie set for {@code cookieHost} goes to {@code domain} (also its subdomains). */
    public static boolean belongs(@Nullable String cookieHost, String domain) {
        String h = stripDots(cookieHost == null ? "" : cookieHost);
        return h.equals(domain) || h.endsWith("." + domain);
    }

    /**
     * The step's values from what the window saw, or null while the login isn't finished: the page must have reached
     * where the bridge says it ends, and every required field must have a value of the shape it asks for.
     *
     * @param headers what the page sent, by lower-case name
     */
    public static @Nullable Map<String, String> captured(BridgeSignIn.CookieParams p, @Nullable String location, Map<String, String> cookies,
                                                         Map<String, String> headers) {
        return captured(p, location, cookies, headers, Map.of());
    }

    /**
     * The step's values as above, with fallbacks for the fields the page didn't send.
     *
     * @param fallbacks by field id, for what the page didn't send ({@link #headerFallbacks})
     */
    public static @Nullable Map<String, String> captured(BridgeSignIn.CookieParams p, @Nullable String location, Map<String, String> cookies,
                                                         Map<String, String> headers, Map<String, String> fallbacks) {
        String until = p.waitForUrlPattern();
        if (until != null && (location == null || !Pattern.compile(until).matcher(location).find())) return null;
        Map<String, String> out = new HashMap<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            String v = value(f, cookies, headers);
            if ((v == null || v.isBlank()) && fallbacks.containsKey(f.id())) v = fallbacks.get(f.id());
            String shape = f.pattern();
            boolean ok = v != null && !v.isBlank() && (shape == null || Pattern.compile(shape).matcher(v).find());
            if (ok) out.put(f.id(), v);
            else if (f.required()) return null;
        }
        return out;
    }

    /**
     * What to send for headers only a live page has, where the bridge manages without them. mautrix-linkedin checks that
     * they look right, and then replaces both with its own defaults unless X-LI-Track names LinkedIn's web client
     * (pkg/linkedingo/client.go): so this doesn't pretend to be any browser, it asks for those defaults. Empty elsewhere.
     */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "header names a bridge's login step gives, matched to choose a default value; nothing is allowed by it")
    public static Map<String, String> headerFallbacks(Network n, BridgeSignIn.CookieParams p) {
        if (n != Network.LINKEDIN) return Map.of();
        Map<String, String> out = new HashMap<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            BridgeSignIn.Source h = headerSource(f);
            if (h == null || isCookieHeader(h)) continue;
            String name = h.name().toLowerCase(Locale.ROOT);
            if (name.equals("x-li-track")) out.put(f.id(), "{\"clientVersion\":\"\"}");
            else if (name.equals("x-li-page-instance")) out.put(f.id(), "urn:li:page:messaging_thread");
        }
        return out;
    }

    /**
     * The browser (its user agent) to sign in as: the one the step asks for, or the one the bridge will use the session as;
     * null when neither is known. LinkedIn cancels a session used under another identity, and mautrix-linkedin
     * v0.2611.0 names none but keeps its own when the login doesn't send one (pkg/linkedingo/client.go, defaultBrowserHeaders).
     */
    public static @Nullable String identity(Network n, BridgeSignIn.CookieParams p) {
        String asked = p.userAgent();
        if (asked != null && !asked.isBlank()) return asked;
        return n == Network.LINKEDIN ? LINKEDIN_BROWSER : null;
    }

    /** Whether these are a signed-in session: networks have guest cookies too (mautrix/linkedin#67). */
    public static boolean signedIn(Network n, Map<String, String> cookies) {
        return CookieSpec.find(n).map(s -> s.missing(cookies).isEmpty()).orElse(true);
    }

    private static @Nullable String value(BridgeSignIn.CookieField f, Map<String, String> cookies, Map<String, String> headers) {
        BridgeSignIn.Source h = headerSource(f);
        if (h != null) return isCookieHeader(h) ? cookieHeader(cookies) : headers.get(h.name().toLowerCase(Locale.ROOT));
        BridgeSignIn.Source c = cookieSource(f);
        return c == null ? null : cookies.get(c.name());
    }

    private static String cookieHeader(Map<String, String> cookies) {
        return cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue()).collect(Collectors.joining("; "));
    }

    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "a header name a bridge's login step gives, matched to know where the cookies go; nothing is allowed by it")
    private static boolean isCookieHeader(BridgeSignIn.Source s) { return "Cookie".equalsIgnoreCase(s.name()); }

    private static BridgeSignIn.@Nullable Source headerSource(BridgeSignIn.CookieField f) {
        for (BridgeSignIn.Source s : f.sources()) if ("request_header".equals(s.type()) && !s.name().isBlank()) return s;
        return null;
    }

    public static CookieSpec spec(Network n, BridgeSignIn.CookieParams p) {
        Set<String> required = new LinkedHashSet<>();
        Set<String> optional = new LinkedHashSet<>();
        Set<String> domains = new LinkedHashSet<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            BridgeSignIn.Source s = cookieSource(f);
            if (s == null) continue;
            (f.required() ? required : optional).add(s.name());
            String domain = s.cookieDomain();
            String d = domain != null ? domain : host(p.url());
            if (d != null) domains.add(stripDots(d));
        }
        String site = host(p.url());
        if (domains.isEmpty() && site != null) domains.add(stripDots(site));
        return CookieSpec.of(n, required, optional, domains);
    }

    /** The cookies found, keyed by the bridge's field ids (what the step submission expects). */
    public static Map<String, String> values(BridgeSignIn.CookieParams p, SessionCookies found) {
        Map<String, String> out = new HashMap<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            BridgeSignIn.Source s = cookieSource(f);
            if (s == null) continue;
            String v = found.values().get(s.name());
            if (v != null && !v.isBlank()) out.put(f.id(), v);
        }
        return out;
    }

    /** The longest value a bridge's field is sent: a session's cookie or a header is far shorter. */
    public static final int MOST_VALUE_CHARS = 4096;

    /**
     * Of {@code given}, only what {@code p} asks for: its fields' ids, each value no longer than {@link #MOST_VALUE_CHARS}
     * and in its field's shape (a pattern Java can't read is left to the bridge), whatever gave them (a site, a browser,
     * a file).
     */
    public static Map<String, String> checked(BridgeSignIn.CookieParams p, Map<String, String> given) {
        Map<String, String> out = new HashMap<>();
        for (BridgeSignIn.CookieField f : p.fields()) {
            String v = given.get(f.id());
            if (v != null && !v.isEmpty() && v.length() <= MOST_VALUE_CHARS
                    && shape(f).map(s -> s.matcher(v).find()).orElse(true)) out.put(f.id(), v); // no shape: the bridge checks it
        }
        return out;
    }

    /** {@code f}'s shape, the pattern its value must have; empty if it has none or one Java can't read. */
    public static java.util.Optional<Pattern> shape(BridgeSignIn.CookieField f) {
        String pattern = f.pattern();
        if (pattern == null) return java.util.Optional.empty();
        try {
            return java.util.Optional.of(Pattern.compile(pattern));
        } catch (java.util.regex.PatternSyntaxException unreadable) {
            return java.util.Optional.empty();
        }
    }

    /**
     * A script for the page that wraps XMLHttpRequest and fetch once per page, noting only the {@code wanted} headers
     * (lower case) as they go by, and returns those seen so far as a JSON object. It never changes what's sent.
     */
    public static String headerScript(Set<String> wanted) {
        String names;
        try {
            names = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(wanted);
        } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
        return """
                (function () {
                  if (window.__unichatHooked) return;
                  window.__unichatHooked = true;
                  window.__unichatHeaders = {};
                  var wanted = %s;
                  function note(name, value) {
                    var n = String(name).toLowerCase();
                    if (value && wanted.indexOf(n) >= 0) window.__unichatHeaders[n] = String(value);
                  }
                  var set = XMLHttpRequest.prototype.setRequestHeader;
                  XMLHttpRequest.prototype.setRequestHeader = function (name, value) {
                    note(name, value);
                    return set.apply(this, arguments);
                  };
                  if (window.fetch) {
                    var original = window.fetch;
                    window.fetch = function (input, init) {
                      try {
                        var h = (init && init.headers) || (input && input.headers);
                        if (h && typeof h.forEach === 'function' && !Array.isArray(h)) h.forEach(function (v, n) { note(n, v); });
                        else if (h) for (var k in h) note(k, h[k]);
                      } catch (e) {}
                      return original.apply(this, arguments);
                    };
                  }
                })();
                JSON.stringify(window.__unichatHeaders || {});
                """.formatted(names);
    }

    private static BridgeSignIn.@Nullable Source cookieSource(BridgeSignIn.CookieField f) {
        for (BridgeSignIn.Source s : f.sources()) if ("cookie".equals(s.type()) && !s.name().isBlank()) return s;
        return null;
    }

    private static @Nullable String host(@Nullable String url) {
        try {
            return url == null ? null : URI.create(url).getHost();
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** "www.instagram.com" and ".instagram.com" both mean instagram.com for cookie matching. */
    private static String stripDots(String d) {
        String s = d.toLowerCase(Locale.ROOT);
        while (s.startsWith(".")) s = s.substring(1);
        return s.startsWith("www.") ? s.substring(4) : s;
    }
}
