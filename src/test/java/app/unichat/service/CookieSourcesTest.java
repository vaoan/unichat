package app.unichat.service;

import app.unichat.api.BridgeCookies;
import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSession;
import app.unichat.api.CookieTxtResult;
import app.unichat.api.SessionCookies;
import app.unichat.api.SignIns;
import app.unichat.login.FakeBrowserSignIn;
import app.unichat.model.Network;
import app.unichat.support.UploadFolder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where a cookie step's session comes from: the person's browsers, a cookies.txt, the window's own site, or Chrome. */
class CookieSourcesTest {
    static BridgeSignIn.CookieField cookie(String id, String name) {
        return new BridgeSignIn.CookieField(id, true, List.of(new BridgeSignIn.Source("cookie", name, "instagram.com")));
    }

    static final BridgeSignIn.CookieParams INSTAGRAM = new BridgeSignIn.CookieParams("https://www.instagram.com/", null,
            List.of(cookie("sessionid", "sessionid"), cookie("csrftoken", "csrftoken")), null, null);
    static final BridgeSignIn.CookieParams LINKEDIN = new BridgeSignIn.CookieParams("https://www.linkedin.com/", null, List.of(
            new BridgeSignIn.CookieField("cookie", true, List.of(new BridgeSignIn.Source("cookie", "li_at", "linkedin.com"))),
            new BridgeSignIn.CookieField("x-li-track", true, List.of(new BridgeSignIn.Source("request_header", "X-LI-Track", null)))),
            null, null);
    static final String SECRET = "s3cr3t-session-value";
    static final SessionCookies COOKIES = new SessionCookies(Network.INSTAGRAM, Map.of("sessionid", SECRET, "csrftoken", "tok-9"));

    private final FakeBrowserSignIn browser = new FakeBrowserSignIn();

    private static List<String> ids(List<SignIns.Choice> choices) {
        return choices.stream().map(SignIns.Choice::id).toList();
    }

    @Test
    void sessionsFoundAreLabelsAndTheirCookiesStayInside() {
        browser.sessions = List.of(new BrowserSession("Firefox", "default", COOKIES), new BrowserSession("Chrome", "", COOKIES));
        CookieSources sources = new CookieSources(Network.INSTAGRAM, browser, false, Runnable::run);
        sources.look(INSTAGRAM);
        List<SignIns.Choice> choices = sources.choices(INSTAGRAM);
        assertEquals(List.of("session:0", "session:1", "file"), ids(choices));
        // One label for a session whichever way in shows it: the bridge's own sign-in and the bot's.
        assertEquals(SignInTexts.sessionLabel("Instagram", browser.sessions.get(0)), choices.get(0).title());
        assertEquals(SignInTexts.sessionLabel("Instagram", browser.sessions.get(1)), choices.get(1).title());
        assertEquals(SignIns.Look.FILE, choices.get(2).look());
        assertFalse(choices.toString().contains(SECRET), "no value in what a window is given");
        assertEquals(BridgeCookies.values(INSTAGRAM, COOKIES), sources.values(INSTAGRAM, "session:0"));
        assertNull(sources.values(INSTAGRAM, "session:7"));
    }

    @Test
    void aWindowThatCantEmbedIsOfferedChromeForAnyCookieNetwork() {
        browser.installed = Path.of("chrome");
        browser.sessions = List.of(new BrowserSession("Firefox", "default", COOKIES));
        CookieWays cant = new CookieWays(new CookieSources(Network.INSTAGRAM, browser, false, Runnable::run));
        cant.look();
        List<SignIns.Choice> choices = cant.choices();
        assertEquals(List.of("session:0", "chrome", "file", "paste"), ids(choices));
        assertEquals(app.unichat.support.I18n.t("login.pane.signInChrome"), choices.get(1).title());
        assertEquals(app.unichat.support.I18n.t("login.pane.chromeA11y", "Instagram"), choices.get(1).a11y());
        assertEquals(SignInTexts.sessionLabel("Instagram", browser.sessions.getFirst()), choices.getFirst().title());
        assertEquals(SignIns.Look.LINK, choices.getLast().look());
        assertEquals(COOKIES.values(), cant.found("session:0"));
        assertFalse(choices.toString().contains(SECRET));
        CookieWays can = new CookieWays(new CookieSources(Network.INSTAGRAM, browser, true, Runnable::run));
        can.look();
        assertEquals(List.of("session:0", "here", "file", "paste"), ids(can.choices()), "its own site rather than Chrome");
        browser.sessions = List.of();
        CookieWays none = new CookieWays(new CookieSources(Network.INSTAGRAM, browser, false, Runnable::run));
        none.look();
        assertEquals(List.of("chrome", "file", "paste"), ids(none.choices()));
    }

    @Test
    void hereOnlyForAWindowThatEmbeds() {
        CookieSources cant = new CookieSources(Network.INSTAGRAM, browser, false, Runnable::run);
        cant.look(INSTAGRAM);
        assertFalse(ids(cant.choices(INSTAGRAM)).contains("here"));
        CookieSources can = new CookieSources(Network.INSTAGRAM, browser, true, Runnable::run);
        can.look(INSTAGRAM);
        assertTrue(ids(can.choices(INSTAGRAM)).contains("here"));
        assertEquals(SignIns.Embed.Mode.COOKIES, can.embed(INSTAGRAM).mode());
        CookieSources linkedin = new CookieSources(Network.LINKEDIN, browser, true, Runnable::run);
        linkedin.look(LINKEDIN);
        assertEquals(List.of("here"), ids(linkedin.choices(LINKEDIN)), "a capture has no session nor file to offer");
        SignIns.Embed e = linkedin.embed(LINKEDIN);
        assertEquals(SignIns.Embed.Mode.CAPTURE, e.mode());
        assertEquals(LINKEDIN, e.params());
    }

    @Test
    void anUploadedCookieFileIsDeletedOnceReadAndThePersonsOwnNever(@TempDir Path own) throws Exception {
        CookieSources sources = new CookieSources(Network.INSTAGRAM, browser, false, Runnable::run);
        Path folder = Files.createDirectories(UploadFolder.path().resolve("test-" + System.nanoTime()));
        Path uploaded = Files.writeString(folder.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        browser.cookieTxt = CookieTxtResult.error("unreadable");
        assertEquals(CookieTxtResult.Kind.ERROR, sources.read(sources.spec(INSTAGRAM), uploaded).kind());
        assertFalse(Files.exists(uploaded), "gone even when it couldn't be read");
        Path mine = Files.writeString(own.resolve("cookies.txt"), "# Netscape HTTP Cookie File\n");
        browser.cookieTxt = CookieTxtResult.ok(COOKIES);
        assertEquals(CookieTxtResult.Kind.OK, sources.read(sources.spec(INSTAGRAM), mine).kind());
        assertTrue(Files.exists(mine), "a file on the person's own disk is theirs");
        assertEquals(List.of(uploaded, mine), browser.readFiles());
    }

    @Test
    void leavingClosesChromeAtOnce() {
        browser.chrome = Path.of("chrome");
        ManualWork work = new ManualWork();
        CookieSources sources = new CookieSources(Network.LINKEDIN, browser, false, work);
        sources.look(LINKEDIN);
        assertTrue(ids(sources.choices(LINKEDIN)).contains("chrome"));
        AtomicReference<@org.jspecify.annotations.Nullable Object> got = new AtomicReference<>("nothing yet");
        sources.chrome(LINKEDIN, (values, problem) -> got.set(values));
        sources.cancel();
        assertEquals(1, browser.chromeCancelled(), "closed before its wait ended");
        work.runAll();
        assertNull(got.get(), "a Chrome left gives nothing");
        assertNotNull(sources);
    }

    @Test
    void whatChromeGivesReachesTheStep() {
        browser.chrome = Path.of("chrome");
        browser.chromeAnswer = Map.of("li_at", "from-chrome");
        ManualWork work = new ManualWork();
        CookieSources sources = new CookieSources(Network.LINKEDIN, browser, false, work);
        AtomicReference<@org.jspecify.annotations.Nullable Object> got = new AtomicReference<>("nothing yet");
        sources.chrome(LINKEDIN, (values, problem) -> got.set(values));
        browser.letChromeAnswer();
        work.runAll();
        assertEquals(Map.of("li_at", "from-chrome"), got.get());
        assertEquals(0, browser.chromeCancelled());
    }

    @Test
    void chromeLeftAsItIsMadeReadyNeverStarts() {
        FakeBrowserSignIn fake = new FakeBrowserSignIn();
        fake.installed = Path.of("chrome");
        CookieSources sources = new CookieSources(Network.INSTAGRAM, fake, false, Runnable::run);
        fake.onChrome = sources::cancel;
        List<String> heard = new java.util.ArrayList<>();
        sources.chromeForBot(BridgeCookies.paramsFor(Network.INSTAGRAM, app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM)),
                (values, problem) -> heard.add(String.valueOf(values)));
        assertEquals(0, fake.chromeRuns(), "no Chrome waits for a sign-in nobody will finish");
        assertEquals(List.of("null"), heard);
    }

    @Test
    void aSecondChromeClosesTheFirst() {
        FakeBrowserSignIn fake = new FakeBrowserSignIn();
        fake.installed = Path.of("chrome");
        CookieSources sources = new CookieSources(Network.INSTAGRAM, fake, false, new ManualWork());
        var params = BridgeCookies.paramsFor(Network.INSTAGRAM, app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM));
        sources.chromeForBot(params, (values, problem) -> { });
        sources.chromeForBot(params, (values, problem) -> { });
        assertEquals(1, fake.chromeCancelled(), "one Chrome at a time: none is left open with its debugging port");
    }
}
