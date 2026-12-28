package app.unichat.login;

import app.unichat.api.BrowserSignIn;

import app.unichat.api.BridgeCookies;

import app.unichat.api.BridgeSignIn;

import app.unichat.support.I18n;
import app.unichat.model.Network;
import app.unichat.support.DevTools;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Signing in through the person's real Chrome, for what doesn't work in an embedded window: Google refuses those.
 *
 * <p>Chrome runs on an empty profile of its own. Only the tab that opens the site presents itself as the browser the bridge will
 * use, since LinkedIn cancels a session used under a different identity (mautrix/linkedin#61). Google's window is a tab of its own:
 * nothing is attached to it, so it sees Chrome as it is, because Google refuses a browser that contradicts itself. The session is
 * read once the page reaches the end of the login, and the profile, signed-in Google included, is then deleted.
 */
public final class ChromeLogin implements BrowserSignIn.ChromeRun {
    private static final Duration POLL = Duration.ofMillis(1_500);
    /**
     * The debugging port is open while Chrome waits, and any program on this computer can drive the browser through it, so no
     * longer than a login takes: email, password and a code or passkey on the phone are two or three minutes; five leave room.
     */
    static final Duration MAX_WAIT = Duration.ofMinutes(5);
    /** What a look at Chrome returns when its last window is closed (compared by identity: never the step's values). */
    static final Map<String, String> CLOSED = java.util.Collections.unmodifiableMap(new LinkedHashMap<>());
    private static final int NO_TABS_LIMIT = 3;

    private final Network network;
    private final BridgeSignIn.CookieParams params;
    private final ChromeProcess chrome;
    private volatile @Nullable DevTools siteTab;
    private final Duration maxWait;
    private final Duration poll;
    private volatile boolean cancelled;
    /** Each page-filled field's shape, by id ({@link #shapes}). */
    private final Map<String, Pattern> shapes;
    /** Opened by {@link #cancel}: every wait here ends at once, so Chrome closes now, not at the next look. */
    private final CountDownLatch cancelSignal = new CountDownLatch(1);

    public ChromeLogin(Network network, BridgeSignIn.CookieParams params, Path chrome, Path profile) {
        this(network, params, chrome, profile, false);
    }

    ChromeLogin(Network network, BridgeSignIn.CookieParams params, Path chrome, Path profile, boolean headless) {
        this(network, params, chrome, profile, headless, MAX_WAIT, POLL);
    }

    ChromeLogin(Network network, BridgeSignIn.CookieParams params, Path chrome, Path profile, boolean headless, Duration maxWait,
                Duration poll) {
        this.maxWait = maxWait;
        this.poll = poll;
        this.network = network;
        this.params = params;
        this.chrome = new ChromeProcess(chrome, profile, headless);
        this.shapes = shapes(params);
    }

    /**
     * The shape of each field the page fills, read once; a field with none, or one Java can't read, is left out: no
     * value is taken for it (it goes into a bot's command).
     */
    private static Map<String, Pattern> shapes(BridgeSignIn.CookieParams params) {
        Map<String, Pattern> out = new java.util.HashMap<>();
        for (BridgeSignIn.CookieField f : params.fields()) BridgeCookies.shape(f).ifPresent(s -> out.put(f.id(), s));
        return out;
    }

    /** Whether every field the page fills has a shape to check its value against. */
    private boolean everyPageFieldShaped() {
        return params.fields().stream().filter(ChromeLogin::fromThePage).allMatch(f -> shapes.containsKey(f.id()));
    }

    private static boolean fromThePage(BridgeSignIn.CookieField f) {
        return f.sources().stream().anyMatch(s -> "special".equals(s.type()));
    }

    /** Whether this network needs it: only LinkedIn, whose bridge has the identity problem and whose users sign in with Google. */
    public static boolean usefulFor(Network n) { return n == Network.LINKEDIN; }

    /** Chrome, or a browser built on it, if there's one; null otherwise. */
    public static @Nullable Path findChrome() { return ChromeProcess.find(); }

    /** Blocks until signed in: the step's values, or null if the person closed Chrome or {@link #cancel cancelled}. */
    @Override
    public @Nullable Map<String, String> run() throws IOException, InterruptedException {
        if (cancelled) return null; // left before it ran: no Chrome starts
        if (params.extractJs() != null && !everyPageFieldShaped()) throw ChromeTabs.failure("login.chrome.unreadableShape", null);
        try { // NOPMD: UseTryWithResources, the finally stops Chrome and its tab, not one stream
            ChromeTabs browser = chrome.start(() -> cancelled, this::pause);
            if (browser == null) return null;
            openSite(browser);
            String until = params.waitForUrlPattern();
            Pattern end = Pattern.compile(until == null ? ".*" : until);
            String domain = BridgeCookies.cookieDomain(params);
            int[] noTabs = {0};
            return waitForLogin(() -> {
                List<String> tabs = browser.pages();
                // On a Mac, closing the last window leaves the program running.
                noTabs[0] = tabs.isEmpty() ? noTabs[0] + 1 : 0;
                if (noTabs[0] >= NO_TABS_LIMIT) return CLOSED;
                for (String url : tabs) {
                    if (!end.matcher(url).find()) continue;
                    Map<String, String> values = values(url, browser.cookies(domain), evaluated());
                    if (values != null) return values;
                }
                return null;
            });
        } finally {
            // Read, cancelled, closed, out of time or failed: Chrome and its debugging port go now.
            DevTools tab = siteTab; // NOPMD: CloseResource, closed on the next line
            if (tab != null) tab.close();
            chrome.stop();
        }
    }

    /** One look at Chrome: the step's values, {@link #CLOSED}, or null to look again. */
    @FunctionalInterface
    interface Look {
        @Nullable Map<String, String> next() throws IOException, InterruptedException;
    }

    /** Looks every {@code poll} until {@code look} has the values; null once cancelled, closed, Chrome gone or out of time. */
    @Nullable Map<String, String> waitForLogin(Look look) throws IOException, InterruptedException {
        long deadline = System.nanoTime() + maxWait.toNanos();
        while (!cancelled && chrome.alive() && System.nanoTime() - deadline < 0) {
            Map<String, String> found = look.next();
            if (found == CLOSED) return null;
            if (found != null) return found;
            if (pause(poll)) return null;
        }
        return null;
    }

    /** Waits {@code d}, or less if the login is cancelled meanwhile: true then. */
    private boolean pause(Duration d) throws InterruptedException {
        return cancelSignal.await(d.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** The connection stays open during the login: the tab's identity lasts as long as it does. */
    private void openSite(ChromeTabs browser) throws IOException, InterruptedException {
        String socket = null;
        for (int i = 0; i < 100 && socket == null && !cancelled; i++) {
            socket = browser.blankTab();
            if (socket == null) { var _ = pause(Duration.ofMillis(100)); }
        }
        if (socket == null) throw new IOException(I18n.t("login.chrome.noStart"));
        DevTools tab = ChromeTabs.connect(socket); // NOPMD: CloseResource, kept as siteTab; run() closes it
        siteTab = tab;
        String agent = BridgeCookies.identity(network, params);
        if (agent != null) { var _ = ChromeTabs.ask(tab, ChromeTabs.identity(agent)); }
        var _ = ChromeTabs.ask(tab, ChromeTabs.navigate(params.url()));
    }

    /** Stops waiting now: {@link #run} closes Chrome (and its debugging port) and returns null. */
    @Override
    public void cancel() {
        cancelled = true;
        cancelSignal.countDown();
    }

    /** The step's values from these cookies, or null while the session isn't there yet. */
    @Nullable Map<String, String> values(String url, Map<String, String> cookies) {
        return values(url, cookies, null);
    }

    /**
     * The step's values, or null while the session isn't there yet. With a script to run in the page, they are what it
     * gave ({@code extracted}), in every field filled from the page, and only in the shape the field asks for.
     */
    @Nullable Map<String, String> values(String url, Map<String, String> cookies, @Nullable String extracted) {
        if (params.extractJs() != null) return fromPage(extracted);
        if (!BridgeCookies.signedIn(network, cookies)) return null;
        return BridgeCookies.captured(params, url, cookies, Map.of(), BridgeCookies.headerFallbacks(network, params));
    }

    private @Nullable Map<String, String> fromPage(@Nullable String extracted) {
        if (extracted == null) return null;
        Map<String, String> out = new LinkedHashMap<>();
        for (BridgeSignIn.CookieField f : params.fields()) {
            if (!fromThePage(f)) continue;
            Pattern shape = shapes.get(f.id());
            // A value a page gave goes into a bot's command: with no shape to check it against, it isn't taken.
            if (shape == null || !shape.matcher(extracted).matches()) return null;
            out.put(f.id(), extracted);
        }
        return out.isEmpty() ? null : out;
    }

    /** What the step's script says in the site's tab; null with no script, no tab or no text. */
    private @Nullable String evaluated() throws IOException, InterruptedException {
        DevTools tab = siteTab;
        if (params.extractJs() == null || tab == null) return null;
        return ChromeTabs.evaluatedIn(ChromeTabs.ask(tab, ChromeTabs.evaluate(script(params))));
    }

    /** The step's script, run only while the tab is on the sign-in's own site: another site would choose what it says. */
    static String script(BridgeSignIn.CookieParams p) {
        URI u = URI.create(p.url());
        String origin = u.getScheme() + "://" + u.getHost() + (u.getPort() < 0 ? "" : ":" + u.getPort());
        return "(location.origin === " + ChromeTabs.jsString(origin) + ") ? (" + p.extractJs() + ") : null";
    }
}
