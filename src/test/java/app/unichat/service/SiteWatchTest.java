package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import app.unichat.support.ManualLater;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** When a window's own site has given enough is the core's: the window only says what the page shows (review). */
final class SiteWatchTest {
    private final ManualLater later = new ManualLater();
    private final List<Map<String, String>> given = new CopyOnWriteArrayList<>();
    private final SiteWatch watch = new SiteWatch(later, given::add);

    private static SignIns.SiteCookie cookie(String name, String value, String domain) {
        return new SignIns.SiteCookie(name, value, domain);
    }

    @Test
    void aSitesCookiesAreEnoughOnceTheSpecHasThemAllAndOnlyItsOwn() {
        SignIns.Embed site = new SignIns.Embed(SignIns.Embed.Mode.COOKIES, Network.INSTAGRAM, null).asked(1);
        assertEquals("", site.script(), "nothing to run in the page");
        assertFalse(watch.seen(site, new SignIns.Seen("https://www.instagram.com/", List.of(cookie("sessionid", "s", ".instagram.com"),
                cookie("csrftoken", "c", ".evil.example")), null)), "another site's cookie isn't the network's");
        assertTrue(given.isEmpty());
        assertTrue(watch.seen(site, new SignIns.Seen("https://www.instagram.com/", List.of(cookie("sessionid", "s", ".instagram.com"),
                cookie("csrftoken", "c", "www.instagram.com")), null)));
        assertEquals(List.of(Map.of("sessionid", "s", "csrftoken", "c")), given);
        assertTrue(watch.seen(site, new SignIns.Seen("", List.of(), null)), "done: the window closes");
        assertEquals(1, given.size(), "handed once");
    }

    @Test
    void discordsTokenIsTheScriptsAnswerWhenItIsOne() {
        SignIns.Embed site = new SignIns.Embed(SignIns.Embed.Mode.TOKEN, Network.DISCORD, null).asked(2);
        assertEquals(app.unichat.api.DiscordToken.LOGIN_URL, site.url());
        assertEquals(app.unichat.api.DiscordToken.EXTRACT_JS, site.script());
        String app = "https://discord.com/channels/@me";
        assertFalse(watch.seen(site, new SignIns.Seen(app, List.of(), "not a token")));
        assertFalse(watch.seen(site, new SignIns.Seen(app, List.of(), null)));
        assertFalse(watch.seen(site, new SignIns.Seen("https://discord.com.evil.example/channels/@me", List.of(), DiscordSignInTest.TOKEN)),
                "a page elsewhere could hand over a stranger's token");
        assertFalse(watch.seen(site, new SignIns.Seen(site.url(), List.of(), DiscordSignInTest.TOKEN)), "not signed in yet");
        assertTrue(given.isEmpty());
        assertTrue(watch.seen(site, new SignIns.Seen(app, List.of(), DiscordSignInTest.TOKEN)));
        assertEquals(List.of(Map.of(SignIns.Embed.TOKEN, DiscordSignInTest.TOKEN)), given);
        assertFalse(watch.seen(site.asked(3), new SignIns.Seen(app, List.of(), null)), "asked again: watched afresh");
    }

    private static BridgeSignIn.CookieParams linkedin() {
        return new BridgeSignIn.CookieParams("https://www.linkedin.com/login", null, List.of(
                new BridgeSignIn.CookieField("cookie_header", true, List.of(new BridgeSignIn.Source("request_header", "Cookie", null)), "\\bJSESSIONID=[^;]+"),
                new BridgeSignIn.CookieField("track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)), "clientVersion"),
                new BridgeSignIn.CookieField("page", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Page-Instance", null)), "urn:li:page")),
                null, ".*/feed.*");
    }

    private static final List<SignIns.SiteCookie> SIGNED_IN = List.of(cookie("JSESSIONID", "ajax123", ".www.linkedin.com"),
            cookie("li_at", "sesion", ".linkedin.com"));

    @Test
    void aPageThatShowsItsHeadersGivesThemAndOneThatDoesntIsWaitedForThenManagedWithout() {
        SignIns.Embed site = new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, linkedin()).asked(4);
        assertEquals("https://www.linkedin.com/login", site.url());
        assertTrue(site.script().contains("\"x-li-track\""), "the headers watched, written as data");
        assertEquals(app.unichat.api.BridgeCookies.identity(Network.LINKEDIN, linkedin()), site.userAgent(), "the browser the bridge uses");
        String feed = "https://www.linkedin.com/feed/";
        assertFalse(watch.seen(site, new SignIns.Seen(feed, SIGNED_IN, null)), "the page can't run the script yet");
        assertFalse(watch.seen(site, new SignIns.Seen(feed, List.of(cookie("JSESSIONID", "guest", ".linkedin.com")), "{}")), "a guest");
        assertEquals(0, later.pending(), "nothing waited for before signing in");
        assertFalse(watch.seen(site, new SignIns.Seen(feed, SIGNED_IN, "{}")), "signed in, no headers yet");
        assertEquals(1, later.pending(), "the page is given a moment");
        assertFalse(watch.seen(site, new SignIns.Seen(feed, SIGNED_IN, "{}")));
        assertEquals(1, later.pending(), "one wait, from the first look");
        later.runDue(SiteWatch.HEADER_WAIT_MS - 1);
        assertTrue(given.isEmpty());
        later.runDue(1);
        assertEquals(1, given.size(), "managed without them");
        assertTrue(app.unichat.Present.of(given.getFirst().get("track")).contains("clientVersion"));
        assertTrue(watch.seen(site, new SignIns.Seen(feed, SIGNED_IN, "{}")), "done: the window closes");

        given.clear();
        SignIns.Embed again = site.asked(5);
        assertFalse(watch.seen(again, new SignIns.Seen(feed, SIGNED_IN, "{}")));
        assertTrue(watch.seen(again, new SignIns.Seen(feed, SIGNED_IN,
                "{\"x-li-track\":\"{\\\"clientVersion\\\":\\\"1.2.3\\\"}\",\"x-li-page-instance\":\"urn:li:page:d_flagship3_feed\"}")));
        assertEquals("{\"clientVersion\":\"1.2.3\"}", given.getFirst().get("track"), "what the page sent");
        later.runAll();
        assertEquals(1, given.size(), "the wait was let go: nothing more");
    }

    /** What the script answers on another site's page is that page's, never the bridge's headers. */
    @Test
    void headersFromAnotherSitesPageAreNeverTaken() {
        SignIns.Embed site = new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, linkedin()).asked(7);
        String planted = "{\"x-li-track\":\"{\\\"clientVersion\\\":\\\"evil\\\"}\",\"x-li-page-instance\":\"urn:li:page:x\"}";
        assertFalse(watch.seen(site, new SignIns.Seen("https://evil.example/feed/", SIGNED_IN, planted)));
        assertTrue(given.isEmpty(), "nothing taken from another site");
    }

    @Test
    void aWaitLetGoWhenThePageLeavesWhereItEndsOrTheSignInStops() {
        SignIns.Embed site = new SignIns.Embed(SignIns.Embed.Mode.CAPTURE, Network.LINKEDIN, linkedin()).asked(6);
        assertFalse(watch.seen(site, new SignIns.Seen("https://www.linkedin.com/feed/", SIGNED_IN, "{}")));
        assertFalse(watch.seen(site, new SignIns.Seen("https://www.linkedin.com/checkpoint/2fa", SIGNED_IN, "{}")));
        assertEquals(0, later.pending(), "not where it ends: no fallback, no wait");
        assertFalse(watch.seen(site, new SignIns.Seen("https://www.linkedin.com/feed/", SIGNED_IN, "{}")));
        watch.stop();
        later.runAll();
        assertTrue(given.isEmpty(), "stopped: nothing handed");
    }
}
