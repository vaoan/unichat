package app.unichat.matrix;

import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.support.SharedSession;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;


/**
 * Fake bridges that answer like bridgev2's provisioning API (one per network, under {@code /<bridge>}) and a fake bot
 * chat, for the tests of signing in by itself from what the vault carries. Every value here is made up.
 */
class SharedSignInFixture {
    protected static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");
    protected static final Map<String, String> IG = Map.of("sessionid", "ig-sess-7731", "csrftoken", "ig-csrf-5520",
            "ds_user_id", "4242", "mid", "ig-mid-9001", "ig_did", "ig-did-1234");
    protected static final String TOKEN = "MTExMTExMTExMTExMTExMTEx" + ".GaBcDe." + "abcdefghijklmnopqrstuvwxyz0123";
    protected static final String INSTAGRAM_COOKIES = """
            {"login_id":"L1","type":"cookies","step_id":"fi.mau.meta.cookies","cookies":{"url":"https://www.instagram.com/","fields":[
             {"id":"sessionid","required":true,"sources":[]},{"id":"csrftoken","required":true,"sources":[]},
             {"id":"ds_user_id","required":true,"sources":[]},{"id":"mid","required":true,"sources":[]},
             {"id":"ig_did","required":true,"sources":[]}]}}""";
    protected static final String COMPLETE = """
            {"login_id":"L1","type":"complete","step_id":"fi.mau.complete","complete":{"user_login_id":"4242"}}""";

    @SuppressWarnings("NullAway.Init") // set by @BeforeEach before every test
    protected HttpServer server;
    /** Each request: method, path and body. */
    protected final List<String> requests = new CopyOnWriteArrayList<>();
    /** path → answer (status then body); a path not here answers 404. */
    protected final Map<String, String[]> answers = new ConcurrentHashMap<>();
    /** path → answers given in turn, the last one for good (in place of {@link #answers} for that path). */
    protected final Map<String, java.util.Deque<String[]>> inTurn = new ConcurrentHashMap<>();
    protected final List<String> botCommands = new CopyOnWriteArrayList<>();
    protected final List<Network> prepared = new CopyOnWriteArrayList<>();

    @BeforeEach
    void fakeBridges() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(ex.getRequestMethod() + " " + path + " " + body);
            java.util.Deque<String[]> turns = inTurn.get(path);
            String[] a = turns != null ? (turns.size() > 1 ? turns.pollFirst() : turns.peekFirst())
                    : answers.getOrDefault(path, new String[] {"404", "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"no\"}"});
            byte[] b = a[1].getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(app.unichat.Present.of(app.unichat.support.Numbers.intOf(a[0])), b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
        // Instagram: no account yet, its cookie flow, complete after the values.
        answer("instagram", "/v3/whoami", "{\"logins\":[]}");
        answer("instagram", "/v3/login/flows", "{\"flows\":[{\"id\":\"instagram\",\"name\":\"Cookies\",\"description\":\"\"}]}");
        answer("instagram", "/v3/login/start/instagram", INSTAGRAM_COOKIES);
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", COMPLETE);
    }

    /** Where this test's refused values are kept, as a launch keeps them: its own setting, gone after. */
    protected static final String REFUSED = "cloud.sessions.refused.test";

    @AfterEach
    void stop() {
        server.stop(0);
        app.unichat.settings.Settings.get().set(REFUSED, null);
        app.unichat.settings.Settings.get().set(REPLACED, null);
        app.unichat.settings.Settings.get().set(SharedSession.REFUSED_PINS, null);
        // A PIN a test typed and X took is kept: the next test starts without it.
        for (String k : app.unichat.settings.Settings.get().vaultSecrets().keySet()) {
            if (k.startsWith("pin.") || k.startsWith("password.")) app.unichat.settings.Settings.get().set(k, null);
        }
    }

    /** Where this test's replacements of working values are kept, as a launch keeps them: its own setting, gone after. */
    protected static final String REPLACED = "cloud.sessions.replaced.test";

    protected void answer(String bridge, String path, String body) {
        answer(bridge, path, 200, body);
    }

    protected void answer(String bridge, String path, int status, String body) {
        answers.put("/" + bridge + "/_matrix/provision" + path, new String[] {Integer.toString(status), body});
    }

    /** {@code bodies} (each "status body" or a 200 body) answered in turn, the last for good. */
    protected void answerInTurn(String bridge, String path, String... bodies) {
        java.util.Deque<String[]> d = new java.util.concurrent.ConcurrentLinkedDeque<>();
        for (String b : bodies) {
            boolean status = b.length() > 4 && Character.isDigit(b.charAt(0)) && b.charAt(3) == ' ';
            d.add(status ? new String[] {b.substring(0, 3), b.substring(4)} : new String[] {"200", b});
        }
        inTurn.put("/" + bridge + "/_matrix/provision" + path, d);
    }

    /** X: no account yet, its cookie flow, then the X Chat PIN the person types (login {@code T1}). */
    protected void xAsksForThePin() {
        answer("twitter", "/v3/whoami", "{\"logins\":[]}");
        answer("twitter", "/v3/login/flows", "{\"flows\":[{\"id\":\"cookies\",\"name\":\"Cookies\",\"description\":\"\"}]}");
        answer("twitter", "/v3/login/start/cookies", xCookies("T1"));
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.enter_cookies/cookies", xPin("T1"));
    }

    protected static String xCookies(String login) {
        return """
                {"login_id":"%s","type":"cookies","step_id":"fi.mau.twitter.login.enter_cookies","cookies":{"url":"https://x.com/","fields":[
                 {"id":"ct0","required":true,"sources":[]},{"id":"auth_token","required":true,"sources":[]}]}}""".formatted(login);
    }

    protected static String xPin(String login) {
        return """
                {"login_id":"%s","type":"user_input","step_id":"fi.mau.twitter.login.juicebox_pin","instructions":"Enter your X Chat PIN",
                 "user_input":{"fields":[{"type":"2fa_code","id":"pin","name":"PIN"}]}}""".formatted(login);
    }

    protected static final Map<String, String> X_VALUES = Map.of("ct0", "x-ct0-1", "auth_token", "x-auth-1");

    protected static List<String> states(List<app.unichat.service.SignInOutcome> outcomes) {
        return outcomes.stream().map(o -> o.network() + " " + o.account() + " " + o.state()).toList();
    }

    protected List<String> requestsTo(String bridge) {
        return requests.stream().filter(r -> r.contains(" /" + bridge + "/")).toList();
    }

    protected SharedSignIn signIn(SharedSignIn.BotQuery bot, Duration wait) {
        return signIn(prepared::add, bot, wait);
    }

    /** The sign-ins' clock: tests move it on to reach a retry's time. */
    protected final java.util.concurrent.atomic.AtomicReference<Instant> now = new java.util.concurrent.atomic.AtomicReference<>(AT);

    protected SharedSignIn signIn(SharedSignIn.Preparer prepare, SharedSignIn.BotQuery bot, Duration wait) {
        return new SharedSignIn(n -> new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/" + n.protocolId()
                + "/_matrix/provision", "syt_tok", "@yo:localhost"), prepare, bot, wait, new RefusedValues(REFUSED), new SettingMap(REPLACED), now::get);
    }

    protected SharedSignIn signIn() {
        return signIn((n, c) -> {
            botCommands.add(c);
            return "You're not logged in";
        }, Duration.ofDays(365));
    }

    protected static SharedSession session(String bridge, String account, Map<String, String> fields) {
        return new SharedSession(bridge, account, AT, false, fields);
    }
}
