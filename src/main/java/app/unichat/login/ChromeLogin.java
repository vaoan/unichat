package app.unichat.login;

import app.unichat.api.BrowserSignIn;

import app.unichat.api.BridgeCookies;

import app.unichat.api.BridgeSignIn;

import app.unichat.support.Requests;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import app.unichat.model.Network;
import app.unichat.support.DevTools;
import app.unichat.support.Folders;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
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
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration POLL = Duration.ofMillis(1_500);
    /**
     * The debugging port is open while Chrome waits, and any program on this computer can drive the browser through it, so no
     * longer than a login takes: email, password and a code or passkey on the phone are two or three minutes; five leave room.
     */
    static final Duration MAX_WAIT = Duration.ofMinutes(5);
    /** What a look at Chrome returns when its last window is closed (compared by identity: never the step's values). */
    static final Map<String, String> CLOSED = java.util.Collections.unmodifiableMap(new LinkedHashMap<>());
    private static final int NO_TABS_LIMIT = 3;
    private static final String BLANK = "about:blank";

    private final Network network;
    private final BridgeSignIn.CookieParams params;
    private final Path chrome;
    private final Path profile;
    private final boolean headless;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private volatile @Nullable Process process;
    private volatile int debugPort;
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
        this.chrome = chrome;
        this.profile = profile;
        this.headless = headless;
        this.shapes = shapes(params);
    }

    /**
     * The shape of each field the page fills, read once; a field with none, or one Java can't read, is left out: no
     * value is taken for it (it goes into a bot's command).
     */
    private static Map<String, Pattern> shapes(BridgeSignIn.CookieParams params) {
        Map<String, Pattern> out = new java.util.HashMap<>();
        for (BridgeSignIn.CookieField f : params.fields()) {
            String shape = f.pattern();
            if (shape == null) continue;
            try {
                out.put(f.id(), Pattern.compile(shape));
            } catch (java.util.regex.PatternSyntaxException unreadable) {
                // left out: nothing is taken for this field
            }
        }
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
    public static @Nullable Path findChrome() {
        for (Path p : candidates()) {
            if (Files.isExecutable(p)) return p;
        }
        return null;
    }

    @SuppressFBWarnings(value = "DMI_HARDCODED_ABSOLUTE_FILENAME", justification = "where Chrome, Edge and Brave install on a Mac, looked in to find the person's browser")
    static List<Path> candidates() {
        List<Path> out = new ArrayList<>();
        if (Os.windows()) {
            for (String env : List.of("ProgramFiles", "ProgramFiles(x86)", "LOCALAPPDATA")) {
                String base = System.getenv(env);
                if (base == null) continue;
                out.add(Path.of(base, "Google", "Chrome", "Application", "chrome.exe"));
                out.add(Path.of(base, "Microsoft", "Edge", "Application", "msedge.exe"));
                out.add(Path.of(base, "BraveSoftware", "Brave-Browser", "Application", "brave.exe"));
            }
        } else if (Os.mac()) {
            out.add(Path.of("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"));
            out.add(Path.of("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge"));
            out.add(Path.of("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser"));
        } else {
            for (String name : List.of("google-chrome", "google-chrome-stable", "chromium", "chromium-browser", "microsoft-edge", "brave-browser")) {
                out.add(Path.of("/usr/bin", name));
            }
        }
        return out;
    }

    /**
     * Never {@code --enable-automation} nor port 0, which makes {@code navigator.webdriver} true and has Google reject the browser
     * (measured: a chosen port leaves it false); nor {@code --use-mock-keychain}: the person's passkeys live behind the real one.
     */
    static List<String> command(Path chrome, Path profile, int port, boolean headless) {
        List<String> c = new ArrayList<>(List.of(chrome.toString(), "--user-data-dir=" + profile, "--remote-debugging-port=" + port,
                "--no-first-run", "--no-default-browser-check"));
        if (headless) c.addAll(List.of("--headless=new", "--disable-popup-blocking"));
        c.add(BLANK);
        return c;
    }

    /** The identity for one tab, client hints included: a {@code --user-agent} flag would apply to Google too and leave the hints saying otherwise. */
    static String identity(String userAgent) {
        boolean windows = userAgent.contains("Windows");
        boolean mac = userAgent.contains("Macintosh");
        ObjectNode params = JSON.createObjectNode().put("userAgent", userAgent)
                .put("platform", windows ? "Win32" : mac ? "MacIntel" : "Linux x86_64");
        Matcher chromeVersion = Pattern.compile("Chrome/(\\d+)").matcher(userAgent);
        if (chromeVersion.find()) {
            String major = chromeVersion.group(1);
            ObjectNode hints = params.putObject("userAgentMetadata");
            ArrayNode brands = hints.putArray("brands");
            brands.addObject().put("brand", "Google Chrome").put("version", major);
            brands.addObject().put("brand", "Not?A_Brand").put("version", "8");
            brands.addObject().put("brand", "Chromium").put("version", major);
            hints.put("platform", windows ? "Windows" : mac ? "macOS" : "Linux").put("platformVersion", "")
                    .put("architecture", "x86").put("model", "").put("mobile", false).put("bitness", "64");
        }
        return JSON.createObjectNode().put("id", 1).put("method", "Emulation.setUserAgentOverride").set("params", params).toString();
    }

    /**
     * macOS charges a process's permissions to whoever started it, and Unichat doesn't declare Bluetooth: a child Chrome can't reach
     * the phone for a passkey. {@code open} makes it an app of its own, and {@code -W} keeps this process alive as long as Chrome.
     */
    static List<String> launched(List<String> command) {
        Path bundle = Path.of(command.get(0)).getParent();
        for (int up = 0; up < 2 && bundle != null; up++) bundle = bundle.getParent();
        if (bundle == null || !bundle.toString().endsWith(".app")) return command;
        List<String> out = new ArrayList<>(List.of("/usr/bin/open", "-n", "-W", "-a", bundle.toString(), "--args"));
        out.addAll(command.subList(1, command.size()));
        return out;
    }

    /** Blocks until signed in: the step's values, or null if the person closed Chrome or {@link #cancel cancelled}. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "Chrome found at its install place, with our profile folder, a port and fixed flags, as a list, no shell")
    @Override
    public @Nullable Map<String, String> run() throws IOException, InterruptedException {
        if (cancelled) return null; // left before it ran: no Chrome starts
        if (params.extractJs() != null && !everyPageFieldShaped()) throw new Failure(I18n.t("login.chrome.unreadableShape"), null);
        Folders.deleteQuietly(profile);
        Files.createDirectories(profile);
        try { // NOPMD: UseTryWithResources, the finally stops Chrome and its tab, not one stream
            int port = freePort();
            if (cancelled) return null;
            Process started = new ProcessBuilder(launched(command(chrome, profile, port, headless)))
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start();
            process = started;
            awaitDebugPort(started, port);
            debugPort = port;
            openSite(port);
            String until = params.waitForUrlPattern();
            Pattern end = Pattern.compile(until == null ? ".*" : until);
            String domain = BridgeCookies.cookieDomain(params);
            int[] noTabs = {0};
            return waitForLogin(() -> {
                List<String> tabs = tabs(port);
                // On a Mac, closing the last window leaves the program running.
                noTabs[0] = tabs.isEmpty() ? noTabs[0] + 1 : 0;
                if (noTabs[0] >= NO_TABS_LIMIT) return CLOSED;
                for (String url : tabs) {
                    if (!end.matcher(url).find()) continue;
                    Map<String, String> values = values(url, readCookies(port, domain), evaluated());
                    if (values != null) return values;
                }
                return null;
            });
        } finally {
            // Read, cancelled, closed, out of time or failed: Chrome and its debugging port go now.
            DevTools tab = siteTab; // NOPMD: CloseResource, closed on the next line
            if (tab != null) tab.close();
            stop();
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
        while (!cancelled && chromeAlive() && System.nanoTime() - deadline < 0) {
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

    private boolean chromeAlive() {
        Process p = process;
        return p == null || p.isAlive();
    }

    /** The connection stays open during the login: the tab's identity lasts as long as it does. */
    private void openSite(int port) throws IOException, InterruptedException {
        String socket = null;
        for (int i = 0; i < 100 && socket == null && !cancelled; i++) {
            socket = blankTabSocketIn(get(port, "/json/list"));
            if (socket == null) pause(Duration.ofMillis(100));
        }
        if (socket == null) throw new IOException(I18n.t("login.chrome.noStart"));
        DevTools tab = connect(socket); // NOPMD: CloseResource, kept as siteTab; run() closes it
        siteTab = tab;
        String agent = BridgeCookies.identity(network, params);
        if (agent != null) { var _ = ask(tab, identity(agent)); }
        var _ = ask(tab, JSON.createObjectNode().put("id", 2).put("method", "Page.navigate")
                .set("params", JSON.createObjectNode().put("url", params.url())).toString());
    }

    /** The debugging address of the tab Chrome started with, if it's there yet. */
    static @Nullable String blankTabSocketIn(String json) throws IOException {
        for (JsonNode t : JSON.readTree(json)) {
            if ("page".equals(t.path("type").asText()) && BLANK.equals(t.path("url").asText())) return t.path("webSocketDebuggerUrl").asText();
        }
        return null;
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
        return evaluatedIn(ask(tab, JSON.createObjectNode().put("id", 3).put("method", "Runtime.evaluate")
                .set("params", JSON.createObjectNode().put("expression", script(params)).put("returnByValue", true)).toString()));
    }

    /** The step's script, run only while the tab is on the sign-in's own site: another site would choose what it says. */
    static String script(BridgeSignIn.CookieParams p) {
        URI u = URI.create(p.url());
        String origin = u.getScheme() + "://" + u.getHost() + (u.getPort() < 0 ? "" : ":" + u.getPort());
        return "(location.origin === " + JSON.getNodeFactory().textNode(origin) + ") ? (" + p.extractJs() + ") : null";
    }

    /** The most a page's answer may hold: what a step reads is a token, a few hundred characters. */
    static final int MOST_PAGE_CHARS = 4096;

    /** The text a {@code Runtime.evaluate} answer holds; null for anything else, or anything far too long. */
    static @Nullable String evaluatedIn(String response) throws IOException {
        JsonNode value = JSON.readTree(response).path("result").path("result").path("value");
        return value.isTextual() && value.asText().length() <= MOST_PAGE_CHARS ? value.asText() : null;
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "opened on 127.0.0.1 only to find a free port and closed at once; nothing is sent over it")
    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private void awaitDebugPort(Process started, int port) throws IOException, InterruptedException {
        for (int i = 0; i < 200 && !cancelled && started.isAlive(); i++) {
            try {
                get(port, "/json/version");
                return;
            } catch (java.net.ConnectException notYet) {
                pause(Duration.ofMillis(100));
            }
        }
        if (cancelled) throw new InterruptedException();
        throw new IOException(I18n.t("login.chrome.noStart"));
    }

    private String get(int port, String path) throws IOException, InterruptedException {
        return http.send(Requests.to(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(5)).build(),
                HttpResponse.BodyHandlers.ofString()).body();
    }

    private List<String> tabs(int port) throws IOException, InterruptedException {
        try {
            return tabsIn(get(port, "/json/list"));
        } catch (java.net.ConnectException closing) {
            return List.of();
        }
    }

    /** The addresses of the open pages. */
    static List<String> tabsIn(String json) throws IOException {
        List<String> out = new ArrayList<>();
        for (JsonNode t : JSON.readTree(json)) {
            if ("page".equals(t.path("type").asText())) out.add(t.path("url").asText());
        }
        return out;
    }

    private Map<String, String> readCookies(int port, String domain) throws IOException, InterruptedException {
        return cookiesIn(send(port, "{\"id\":1,\"method\":\"Storage.getCookies\"}"), domain);
    }

    /** By name, the cookies of {@code domain}: values exactly as sent, quotes included. */
    static Map<String, String> cookiesIn(String response, String domain) throws IOException {
        Map<String, String> out = new LinkedHashMap<>();
        for (JsonNode c : JSON.readTree(response).path("result").path("cookies")) {
            if (BridgeCookies.belongs(c.path("domain").asText(), domain)) out.put(c.path("name").asText(), c.path("value").asText());
        }
        return out;
    }

    /** Chrome's debugging socket failed: the text {@code key} for the person, {@code cause} for the log. */
    static IOException failure(String key, Throwable cause) {
        return new Failure(I18n.t(key), cause);
    }

    /** A failure already said in the person's words. */
    private static final class Failure extends IOException implements Errors.Told {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Failure(String message, @Nullable Throwable cause) {
            super(message, cause);
        }
    }

    /** One request to the browser over its debugging socket, connected only for this. */
    private String send(int port, String message) throws IOException, InterruptedException {
        try (DevTools browser = connect(JSON.readTree(get(port, "/json/version")).path("webSocketDebuggerUrl").asText())) {
            return ask(browser, message);
        }
    }

    /** A debugging connection, or a failure said in the person's words. */
    private DevTools connect(String url) throws IOException, InterruptedException {
        try {
            return DevTools.connect(http, url);
        } catch (DevTools.Unreachable e) {
            throw failure("login.chrome.noConnect", e);
        }
    }

    /** One request and its answer within 10 seconds, or a failure said in the person's words. */
    private static String ask(DevTools to, String message) throws IOException, InterruptedException {
        try {
            return to.call(message, Duration.ofSeconds(10));
        } catch (DevTools.Silent e) {
            throw failure("login.chrome.noAnswer", e);
        }
    }

    /** Chrome is asked first: on a Mac the process here is only {@code open}, and killing that leaves Chrome running. */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "Process.destroyForcibly kills the process; the Process it returns is the same one")
    private void stop() throws InterruptedException {
        Process p = process;
        if (p != null && p.isAlive()) {
            try {
                if (debugPort > 0) send(debugPort, "{\"id\":1,\"method\":\"Browser.close\"}");
            } catch (IOException alreadyClosing) {
                // Chrome may close before answering; what's left is forced below.
            }
            if (!p.waitFor(5, TimeUnit.SECONDS)) {
                String mine = "--user-data-dir=" + profile;
                ProcessHandle.allProcesses()
                        .filter(h -> h.info().arguments().map(a -> List.of(a).contains(mine)).orElse(false))
                        .forEach(ProcessHandle::destroyForcibly);
                p.descendants().forEach(ProcessHandle::destroyForcibly);
                p.destroyForcibly();
                p.waitFor(5, TimeUnit.SECONDS);
            }
        }
        // The session lives there: gone even if a file resists at first (Chrome still closing it), and again at the next login.
        Folders.deleteQuietly(profile);
    }
}
