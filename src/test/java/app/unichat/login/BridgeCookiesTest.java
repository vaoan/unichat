package app.unichat.login;

import app.unichat.Present;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BridgeCookiesTest {
    private static BridgeLogin.CookieField cookie(String id, String name, @Nullable String domain, boolean required) {
        return new BridgeLogin.CookieField(id, required, List.of(new BridgeLogin.Source("cookie", name, domain)));
    }

    private static final BridgeLogin.CookieParams INSTAGRAM = new BridgeLogin.CookieParams("https://www.instagram.com/", null,
            List.of(cookie("sessionid", "sessionid", ".instagram.com", true), cookie("csrftoken", "csrftoken", "instagram.com", true),
                    cookie("mid", "mid", null, false)), null, null);

    @Test
    void specComesFromWhatTheBridgeAsks() {
        CookieSpec s = BridgeCookies.spec(Network.INSTAGRAM, INSTAGRAM);
        assertEquals(Set.of("sessionid", "csrftoken"), s.required());
        assertEquals(Set.of("mid"), s.optional());
        assertEquals(Set.of("instagram.com"), s.domains());
        assertTrue(s.isForNetwork(".www.instagram.com"));
    }

    @Test
    void foundCookiesGoBackUnderTheBridgesFieldIds() {
        BridgeLogin.CookieParams p = new BridgeLogin.CookieParams("https://x.com", null,
                List.of(cookie("auth", "auth_token", "x.com", true)), null, null);
        Map<String, String> v = BridgeCookies.values(p, new SessionCookies(Network.X, Map.of("auth_token", "abc", "other", "z")));
        assertEquals(Map.of("auth", "abc"), v, "keyed by field id, only what was asked");
    }

    @Test
    void headerOnlyFieldsCantBeCollectedFromCookies() {
        BridgeLogin.CookieParams linkedin = new BridgeLogin.CookieParams("https://www.linkedin.com/", null, List.of(
                cookie("cookie", "li_at", "linkedin.com", true),
                new BridgeLogin.CookieField("x-li-track", true, List.of(new BridgeLogin.Source("request_header", "X-LI-Track", null)))),
                null, null);
        assertFalse(BridgeCookies.canCollect(linkedin));
        assertTrue(BridgeCookies.canCollect(INSTAGRAM));
    }

    /** The browser the bridge's own requests say they are when the login names none (v0.2611.0's defaultBrowserHeaders). */
    @Test
    void linkedinIsSignedInAsTheBrowserItsBridgeWillBe() {
        BridgeLogin.CookieParams silent = new BridgeLogin.CookieParams("https://linkedin.com/login", null, linkedin().fields(), null, null);
        assertEquals("Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36",
                BridgeCookies.identity(Network.LINKEDIN, silent), "LinkedIn cancels a session used as another browser");
        assertEquals("UA", BridgeCookies.identity(Network.LINKEDIN, linkedin()), "what the bridge asks for comes first");
        assertNull(BridgeCookies.identity(Network.SLACK, silent), "no other network's bridge has one");
    }

    /** The browser fields v0.2611.0 added are optional: without them the bridge keeps that same identity. */
    @Test
    void theBrowserFieldsLinkedinDoesNotRequireAreNotNeeded() {
        List<BridgeLogin.CookieField> fields = new ArrayList<>(linkedin().fields());
        fields.add(new BridgeLogin.CookieField("fi.mau.linkedin.login.header.user-agent", false, List.of(
                new BridgeLogin.Source("request_header", "User-Agent", null),
                new BridgeLogin.Source("special", "fi.mau.linkedin.login.header.user-agent", null))));
        BridgeLogin.CookieParams now = new BridgeLogin.CookieParams("https://linkedin.com/login", null, fields, null, null);
        assertTrue(BridgeCookies.needsWindowCapture(now));
        Map<String, String> v = Present.of(BridgeCookies.captured(now, "https://www.linkedin.com/feed/", SESSION, SENT));
        assertFalse(v.containsKey("fi.mau.linkedin.login.header.user-agent"));
    }

    /** What mautrix-linkedin asks for. */
    private static BridgeLogin.CookieParams linkedin() {
        return new BridgeLogin.CookieParams("https://linkedin.com/login", "UA", List.of(
                new BridgeLogin.CookieField("cookie_header", true, List.of(new BridgeLogin.Source("request_header", "Cookie", null)), "\\bJSESSIONID=[^;]+"),
                new BridgeLogin.CookieField("track", true, List.of(new BridgeLogin.Source("request_header", "X-LI-Track", null)), "clientVersion"),
                new BridgeLogin.CookieField("page", true, List.of(new BridgeLogin.Source("request_header", "X-LI-Page-Instance", null)), "urn:li:page")),
                null, "^https://www\\.linkedin\\.com/feed.*$");
    }

    private static final Map<String, String> SESSION = new java.util.TreeMap<>(Map.of("JSESSIONID", "ajax", "li_at", "abc"));
    private static final Map<String, String> SENT = Map.of("x-li-track", "{\"clientVersion\":\"1\"}", "x-li-page-instance", "urn:li:page:feed");

    @Test
    void headersTakeTheWindowNotABrowserProfile() {
        assertFalse(BridgeCookies.canCollect(linkedin()));
        assertTrue(BridgeCookies.needsWindowCapture(linkedin()));
        assertEquals(Set.of("x-li-track", "x-li-page-instance"), BridgeCookies.headersToWatch(linkedin()), "Cookie comes from the store");
        assertEquals("linkedin.com", BridgeCookies.cookieDomain(linkedin()));
    }

    @Test
    void itsDoneOnlyWithEverythingAndAtTheEnd() {
        String feed = "https://www.linkedin.com/feed/";
        Map<String, String> v = Present.of(BridgeCookies.captured(linkedin(), feed, SESSION, SENT));
        assertEquals("JSESSIONID=ajax; li_at=abc", v.get("cookie_header"));
        assertEquals("urn:li:page:feed", v.get("page"));
        assertTrue(Present.of(v.get("track")).contains("clientVersion"));
        assertNull(BridgeCookies.captured(linkedin(), "https://www.linkedin.com/checkpoint/2fa", SESSION, SENT), "still in 2FA");
        assertNull(BridgeCookies.captured(linkedin(), feed, SESSION, Map.of()), "no request seen yet");
        assertNull(BridgeCookies.captured(linkedin(), feed, Map.of("li_at", "abc"), SENT), "the shape the bridge wants");
    }

    @Test
    void onlyThatSitesCookies() {
        assertTrue(BridgeCookies.belongs(".linkedin.com", "linkedin.com"));
        assertTrue(BridgeCookies.belongs("www.linkedin.com", "linkedin.com"));
        assertFalse(BridgeCookies.belongs("notlinkedin.com", "linkedin.com"));
    }

    @Test
    void onlyWhereTheBridgeIsKnownToManageWithoutThem() {
        assertEquals(Map.of(), BridgeCookies.headerFallbacks(Network.X, linkedin()));
    }

    @Test
    void aGuestIsNotSignedIn() {
        assertFalse(BridgeCookies.signedIn(Network.LINKEDIN, Map.of("JSESSIONID", "x")));
        assertTrue(BridgeCookies.signedIn(Network.LINKEDIN, Map.of("JSESSIONID", "x", "li_at", "y")));
    }

    @Test
    void aNetworkWithNoGuestCookiesKnownIsSignedInWithWhatItsBridgeAsks() {
        // Slack's bridge asks for its cookies in a step of its own: no rule of ours to wait for, so its window can finish.
        assertTrue(BridgeCookies.signedIn(Network.SLACK, Map.of("d", "x")));
    }

    @Test
    void theWindowCanFinishWithTheFallbacksToo() {
        Map<String, String> fallbacks = BridgeCookies.headerFallbacks(Network.LINKEDIN, linkedin());
        String feed = "https://www.linkedin.com/feed/";
        assertNull(BridgeCookies.captured(linkedin(), feed, SESSION, Map.of()), "real ones first");
        Map<String, String> v = Present.of(BridgeCookies.captured(linkedin(), feed, SESSION, Map.of(), fallbacks));
        assertTrue(Present.of(v.get("track")).contains("clientVersion"));
        Map<String, String> seen = Present.of(BridgeCookies.captured(linkedin(), feed, SESSION, SENT, fallbacks));
        assertEquals("urn:li:page:feed", seen.get("page"), "what the page really sent wins");
        assertNull(BridgeCookies.captured(linkedin(), "https://www.linkedin.com/login", SESSION, Map.of(), fallbacks), "not before the end");
        assertNull(BridgeCookies.captured(linkedin(), feed, Map.of(), Map.of(), fallbacks), "never without the session");
    }
}
