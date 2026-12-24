package app.unichat.login;

import app.unichat.api.BridgeSignIn;

import app.unichat.Present;
import app.unichat.model.Network;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ChromeLoginTest {
    /**
     * 2026-11-23: Chrome's socket failing kept its cause (Error Prone's UnusedException), and the login screen, which
     * shows the deepest cause, said "Connection refused" instead of what went wrong in the person's words.
     */
    @Test
    void aSocketThatFailsSaysSoInThePersonsWordsAndKeepsItsCauseForTheLog() {
        java.net.ConnectException refused = new java.net.ConnectException("Connection refused");
        for (String key : List.of("login.chrome.noConnect", "login.chrome.noAnswer")) {
            java.io.IOException e = ChromeLogin.failure(key, refused);
            assertEquals(app.unichat.support.I18n.t(key), app.unichat.support.Errors.shown(e));
            assertEquals(refused, e.getCause(), "the cause stays, for the log");
        }
    }

    private static final Duration NO_LIMIT = Duration.ofMillis(Long.MAX_VALUE);

    @TempDir Path dir;

    private static BridgeSignIn.CookieParams params(String url) {
        return new BridgeSignIn.CookieParams(url, "Agente-Del-Puente/1.0", List.of(
                new BridgeSignIn.CookieField("cookie_header", true, List.of(new BridgeSignIn.Source("request_header", "Cookie", null)), "\\bJSESSIONID=[^;]+"),
                new BridgeSignIn.CookieField("track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)), "clientVersion"),
                new BridgeSignIn.CookieField("page", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Page-Instance", null)), "urn:li:page")),
                null, ".*/feed.*");
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void chromeIsNeverToldItsAutomatedAndKeepsItsOwnIdentityForGoogle() {
        List<String> c = ChromeLogin.command(Path.of("/x/chrome"), Path.of("/p"), 9333, false);
        assertTrue(c.contains("--remote-debugging-port=9333"), "port 0 turns navigator.webdriver on");
        assertTrue(c.contains("--user-data-dir=/p"), "never the person's own profile");
        assertFalse(c.contains("--enable-automation"));
        assertFalse(c.contains("--use-mock-keychain"), "passkeys need the real Keychain");
        assertFalse(c.contains("--headless=new"));
        assertTrue(c.stream().noneMatch(a -> a.startsWith("--user-agent")), "it would reach Google's window too");
    }

    @Test
    void theSitesTabGetsAnIdentityThatDoesntContradictItself() throws Exception {
        JsonNode p = new ObjectMapper().readTree(ChromeLogin.identity(
                "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36")).path("params");
        assertEquals("Linux x86_64", p.path("platform").asText());
        assertEquals("Linux", p.path("userAgentMetadata").path("platform").asText());
        assertEquals("141", p.path("userAgentMetadata").path("brands").get(0).path("version").asText());
        assertTrue(new ObjectMapper().readTree(ChromeLogin.identity("Agente/1.0")).path("params").path("userAgentMetadata").isMissingNode());
    }

    @Test
    void onAMacChromeIsStartedAsAnAppOfItsOwn() {
        assertEquals(List.of("/usr/bin/open", "-n", "-W", "-a", "/Applications/G C.app", "--args", "--a", "https://l"),
                ChromeLogin.launched(List.of("/Applications/G C.app/Contents/MacOS/G C", "--a", "https://l")));
        List<String> windows = List.of("/Program Files/Google/Chrome/Application/chrome.exe", "--a");
        assertEquals(windows, ChromeLogin.launched(windows));
        assertEquals(List.of("/x/chrome"), ChromeLogin.launched(List.of("/x/chrome")));
    }

    @Test
    void itReadsTabsAndOnlyTheSitesCookiesAsTheyAre() throws Exception {
        assertEquals(List.of("https://a/"), ChromeLogin.tabsIn("[{\"type\":\"page\",\"url\":\"https://a/\"},{\"type\":\"iframe\",\"url\":\"https://b/\"}]"));
        Map<String, String> c = ChromeLogin.cookiesIn("{\"id\":1,\"result\":{\"cookies\":["
                + "{\"name\":\"JSESSIONID\",\"value\":\"\\\"ajax:1\\\"\",\"domain\":\".www.linkedin.com\"},"
                + "{\"name\":\"li_at\",\"value\":\"x\",\"domain\":\".linkedin.com\"},"
                + "{\"name\":\"SID\",\"value\":\"google\",\"domain\":\".google.com\"}]}}", "linkedin.com");
        assertEquals(Map.of("JSESSIONID", "\"ajax:1\"", "li_at", "x"), c);
    }

    static final String TOKEN = "MTIzNDU2Nzg5MDEyMzQ1Njc4OQ.GaBcDe.abcdefghijklmnopqrstuvwxyz0123456789AB";

    /**
     * A shape Java can't read (the bridge's pattern) takes no value from the page, and the sign-in says so in the person's
     * words before Chrome starts, not the regex error's.
     */
    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is run there")
    void aShapeJavaCantReadTakesNothingAndSaysSo() {
        BridgeSignIn.CookieParams params = new BridgeSignIn.CookieParams("https://discord.com/login", null, List.of(
                new BridgeSignIn.CookieField("token", true, List.of(new BridgeSignIn.Source("special", "token", null)), "(?<x")),
                "localStorage.token", null);
        ChromeLogin login = new ChromeLogin(Network.DISCORD, params, Path.of("/x"), dir);
        assertNull(login.values("https://discord.com/channels/@me", Map.of(), TOKEN));
        IOException e = org.junit.jupiter.api.Assertions.assertThrows(IOException.class, login::run);
        assertEquals(app.unichat.support.I18n.t("login.chrome.unreadableShape"), app.unichat.support.Errors.shown(e));
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void aTokenThePageHoldsFillsTheSpecialField() {
        ChromeLogin login = new ChromeLogin(Network.DISCORD, app.unichat.api.DiscordToken.chromeParams(), Path.of("/x"), dir);
        String app = "https://discord.com/channels/@me";
        assertEquals(Map.of("token", TOKEN), login.values(app, Map.of(), TOKEN));
        assertNull(login.values(app, Map.of(), null), "not signed in yet");
        assertNull(login.values(app, Map.of(), TOKEN + "\n!discord logout"), "only a token's shape, nothing after it");
        assertNull(login.values(app, Map.of("token", TOKEN), null), "a cookie isn't the page's token");
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is run there")
    void leftBeforeItRunsNoChromeStarts() throws Exception {
        ChromeLogin login = new ChromeLogin(Network.DISCORD, app.unichat.api.DiscordToken.chromeParams(), Path.of("/x"), dir);
        login.cancel();
        assertNull(login.run(), "nothing is started (here, /x would have failed to start)");
    }

    @Test
    void thePagesScriptRunsOnlyOnTheSignInSite() {
        String js = ChromeLogin.script(app.unichat.api.DiscordToken.chromeParams());
        assertTrue(js.startsWith("(location.origin === \"https://discord.com\") ? ("), js);
        assertTrue(js.contains(app.unichat.api.DiscordToken.EXTRACT_JS));
    }

    @Test
    void aPageAnswerFarTooLongIsntRead() throws Exception {
        String huge = "a".repeat(ChromeLogin.MOST_PAGE_CHARS + 1);
        assertNull(ChromeLogin.evaluatedIn("{\"id\":3,\"result\":{\"result\":{\"type\":\"string\",\"value\":\"" + huge + "\"}}}"));
    }

    @Test
    void whatThePageSaidIsReadAsText() throws Exception {
        assertEquals(TOKEN, ChromeLogin.evaluatedIn("{\"id\":3,\"result\":{\"result\":{\"type\":\"string\",\"value\":\"" + TOKEN + "\"}}}"));
        assertNull(ChromeLogin.evaluatedIn("{\"id\":3,\"result\":{\"result\":{\"type\":\"object\",\"subtype\":\"null\",\"value\":null}}}"));
        assertNull(ChromeLogin.evaluatedIn("{\"id\":3,\"result\":{\"result\":{\"type\":\"number\",\"value\":4}}}"), "only a string");
        assertNull(ChromeLogin.evaluatedIn("{\"id\":3,\"result\":{\"exceptionDetails\":{}}}"));
    }

    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    void aGuestSessionIsNotASession() {
        ChromeLogin login = new ChromeLogin(Network.LINKEDIN, params("https://www.linkedin.com/login"), Path.of("/x"), dir);
        String feed = "https://www.linkedin.com/feed/";
        assertNull(login.values(feed, Map.of("JSESSIONID", "guest", "bcookie", "x")), "no li_at yet");
        Map<String, String> v = Present.of(login.values(feed, Map.of("JSESSIONID", "\"ajax:1\"", "li_at", "x", "bcookie", "b")));
        assertTrue(Present.of(v.get("cookie_header")).contains("bcookie=b"), "every cookie the browser has");
        assertTrue(Present.of(v.get("cookie_header")).contains("JSESSIONID=\"ajax:1\""));
    }

    /** Any program here can drive Chrome through its debugging port while it waits: no longer than a login takes. */
    @Test
    void chromeWaitsNoLongerThanALoginTakes() {
        assertTrue(ChromeLogin.MAX_WAIT.compareTo(Duration.ofMinutes(5)) <= 0, ChromeLogin.MAX_WAIT.toString());
    }

    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "a fixed path the test passes in as input; nothing is read or written there")
    private ChromeLogin waiting(Duration maxWait) {
        return new ChromeLogin(Network.LINKEDIN, params("https://www.linkedin.com/login"), Path.of("/x"), dir, true, maxWait, NO_LIMIT);
    }

    /** Cancelling ends the wait at once, however long the next look would be, so Chrome and its port close right away. */
    @Test
    void cancellingEndsTheWaitAtOnce() throws Exception {
        ChromeLogin login = waiting(Duration.ofDays(1));
        CountDownLatch looked = new CountDownLatch(1);
        CompletableFuture<Map<String, String>> result = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                result.complete(login.waitForLogin(() -> {
                    looked.countDown();
                    return null;
                }));
            } catch (Exception e) {
                result.completeExceptionally(e);
            }
        });
        looked.await();
        login.cancel();
        assertNull(result.get(), "get, not join: JUnit's timeout interrupts it, so a wait that never ends fails");
    }

    @Test
    void outOfTimeItStopsWithoutLooking() throws Exception {
        assertNull(waiting(Duration.ZERO).waitForLogin(() -> fail("no look after the deadline")));
    }

    @Test
    void theValuesOrAClosedWindowEndTheWait() throws Exception {
        assertEquals(Map.of("a", "b"), waiting(Duration.ofDays(1)).waitForLogin(() -> Map.of("a", "b")));
        assertNull(waiting(Duration.ofDays(1)).waitForLogin(() -> ChromeLogin.CLOSED));
    }

    /** On Linux (CI's computers among them) Chrome and the browsers built on it are looked for where packages put them. */
    @Test
    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "the places Linux packages put Chrome, as the code looks there")
    void onLinuxChromeIsLookedForWherePackagesPutIt() {
        org.junit.jupiter.api.Assumptions.assumeFalse(app.unichat.support.Os.mac() || app.unichat.support.Os.windows(), "Linux only");
        assertTrue(ChromeLogin.candidates().contains(Path.of("/usr/bin/google-chrome")), ChromeLogin.candidates().toString());
        assertTrue(ChromeLogin.candidates().contains(Path.of("/usr/bin/chromium")), ChromeLogin.candidates().toString());
    }

    /** With the real browser, off screen: nothing of the person's is touched. */
    @Test
    @EnabledIfSystemProperty(named = "unichat.chromeTests", matches = "true")
    void theRealChromeHandsOverItsHttpOnlyCookiesAndLeavesNothingBehind() throws Exception {
        Path chrome = ChromeLogin.findChrome();
        assertNotNull(chrome);
        AtomicReference<String> agent = new AtomicReference<>();
        AtomicReference<String> popupAgent = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/login", ex -> {
            agent.set(ex.getRequestHeaders().getFirst("User-Agent"));
            ex.getResponseHeaders().add("Set-Cookie", "JSESSIONID=\"ajax:1\"; Path=/");
            ex.getResponseHeaders().add("Set-Cookie", "li_at=secreto; Path=/; HttpOnly");
            byte[] b = "<script>window.open('/popup');setTimeout(function(){location.href='/feed'},1500)</script>".getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "text/html");
            ex.sendResponseHeaders(200, b.length);
            try (var o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.createContext("/popup", ex -> {
            popupAgent.set(ex.getRequestHeaders().getFirst("User-Agent"));
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        server.createContext("/feed", ex -> {
            byte[] b = "<p>hola</p>".getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(200, b.length);
            try (var o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
        Path profile = dir.resolve("perfil");
        try {
            String base = "http://127.0.0.1:" + server.getAddress().getPort();
            Map<String, String> v = new ChromeLogin(Network.LINKEDIN, params(base + "/login"), chrome, profile, true).run();
            assertNotNull(v);
            assertTrue(Present.of(v.get("cookie_header")).contains("li_at=secreto"), "an HttpOnly cookie too");
            assertTrue(Present.of(v.get("track")).contains("clientVersion"));
            assertEquals("Agente-Del-Puente/1.0", agent.get());
            assertNotNull(popupAgent.get(), "the window it opened");
            assertTrue(popupAgent.get().contains("Chrome/"), "a window it opens, like Google's, stays the real Chrome: " + popupAgent.get());
            assertFalse(Files.exists(profile), "the profile is gone");
        } finally {
            server.stop(0);
        }
    }
}
