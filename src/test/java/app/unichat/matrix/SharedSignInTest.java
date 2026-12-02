package app.unichat.matrix;

import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.support.SharedSession;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Signing in by itself from what the vault carries, against a fake bridge that answers like bridgev2's provisioning API
 * (one per network, under {@code /<bridge>}) and a fake bot chat. Every value here is made up.
 */
class SharedSignInTest {
    private static final Instant AT = Instant.parse("2026-12-01T10:00:00Z");
    private static final Map<String, String> IG = Map.of("sessionid", "ig-sess-7731", "csrftoken", "ig-csrf-5520",
            "ds_user_id", "4242", "mid", "ig-mid-9001", "ig_did", "ig-did-1234");
    private static final String TOKEN = "MTExMTExMTExMTExMTExMTEx" + ".GaBcDe." + "abcdefghijklmnopqrstuvwxyz0123";
    private static final String INSTAGRAM_COOKIES = """
            {"login_id":"L1","type":"cookies","step_id":"fi.mau.meta.cookies","cookies":{"url":"https://www.instagram.com/","fields":[
             {"id":"sessionid","required":true,"sources":[]},{"id":"csrftoken","required":true,"sources":[]},
             {"id":"ds_user_id","required":true,"sources":[]},{"id":"mid","required":true,"sources":[]},
             {"id":"ig_did","required":true,"sources":[]}]}}""";
    private static final String COMPLETE = """
            {"login_id":"L1","type":"complete","step_id":"fi.mau.complete","complete":{"user_login_id":"4242"}}""";

    @SuppressWarnings("NullAway.Init") // set by @BeforeEach before every test
    private HttpServer server;
    /** Each request: method, path and body. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    /** path → answer (status then body); a path not here answers 404. */
    private final Map<String, String[]> answers = new ConcurrentHashMap<>();
    /** path → answers given in turn, the last one for good (in place of {@link #answers} for that path). */
    private final Map<String, java.util.Deque<String[]>> inTurn = new ConcurrentHashMap<>();
    private final List<String> botCommands = new CopyOnWriteArrayList<>();
    private final List<Network> prepared = new CopyOnWriteArrayList<>();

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
    private static final String REFUSED = "cloud.sessions.refused.test";

    @AfterEach
    void stop() {
        server.stop(0);
        app.unichat.settings.Settings.get().set(REFUSED, null);
    }

    private void answer(String bridge, String path, String body) {
        answer(bridge, path, 200, body);
    }

    private void answer(String bridge, String path, int status, String body) {
        answers.put("/" + bridge + "/_matrix/provision" + path, new String[] {Integer.toString(status), body});
    }

    /** {@code bodies} (each "status body" or a 200 body) answered in turn, the last for good. */
    private void answerInTurn(String bridge, String path, String... bodies) {
        java.util.Deque<String[]> d = new java.util.concurrent.ConcurrentLinkedDeque<>();
        for (String b : bodies) {
            boolean status = b.length() > 4 && Character.isDigit(b.charAt(0)) && b.charAt(3) == ' ';
            d.add(status ? new String[] {b.substring(0, 3), b.substring(4)} : new String[] {"200", b});
        }
        inTurn.put("/" + bridge + "/_matrix/provision" + path, d);
    }

    /** X: no account yet, its cookie flow, then the X Chat PIN the person types (login {@code T1}). */
    private void xAsksForThePin() {
        answer("twitter", "/v3/whoami", "{\"logins\":[]}");
        answer("twitter", "/v3/login/flows", "{\"flows\":[{\"id\":\"cookies\",\"name\":\"Cookies\",\"description\":\"\"}]}");
        answer("twitter", "/v3/login/start/cookies", xCookies("T1"));
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.enter_cookies/cookies", xPin("T1"));
    }

    private static String xCookies(String login) {
        return """
                {"login_id":"%s","type":"cookies","step_id":"fi.mau.twitter.login.enter_cookies","cookies":{"url":"https://x.com/","fields":[
                 {"id":"ct0","required":true,"sources":[]},{"id":"auth_token","required":true,"sources":[]}]}}""".formatted(login);
    }

    private static String xPin(String login) {
        return """
                {"login_id":"%s","type":"user_input","step_id":"fi.mau.twitter.login.juicebox_pin","instructions":"Enter your X Chat PIN",
                 "user_input":{"fields":[{"type":"2fa_code","id":"pin","name":"PIN"}]}}""".formatted(login);
    }

    private static final Map<String, String> X_VALUES = Map.of("ct0", "x-ct0-1", "auth_token", "x-auth-1");

    private List<String> requestsTo(String bridge) {
        return requests.stream().filter(r -> r.contains(" /" + bridge + "/")).toList();
    }

    private SharedSignIn signIn(SharedSignIn.BotQuery bot, Duration wait) {
        return signIn(prepared::add, bot, wait);
    }

    /** The sign-ins' clock: tests move it on to reach a retry's time. */
    private final java.util.concurrent.atomic.AtomicReference<Instant> now = new java.util.concurrent.atomic.AtomicReference<>(AT);

    private SharedSignIn signIn(SharedSignIn.Preparer prepare, SharedSignIn.BotQuery bot, Duration wait) {
        return new SharedSignIn(n -> new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/" + n.protocolId()
                + "/_matrix/provision", "syt_tok", "@yo:localhost"), prepare, bot, wait, new RefusedValues(REFUSED), now::get);
    }

    private SharedSignIn signIn() {
        return signIn((n, c) -> {
            botCommands.add(c);
            return "You're not logged in";
        }, Duration.ofDays(365));
    }

    private static SharedSession session(String bridge, String account, Map<String, String> fields) {
        return new SharedSession(bridge, account, AT, false, fields);
    }

    private static List<String> states(List<SignInOutcome> outcomes) {
        return outcomes.stream().map(o -> o.network() + " " + o.account() + " " + o.state()).toList();
    }

    @Test
    void anAccountMissingHereIsSignedInThroughTheBridgesOwnSteps() throws Exception {
        SharedSignIn s = signIn();
        List<Network> finished = new CopyOnWriteArrayList<>();
        s.listen(SharedSignIn.told(finished::add, () -> { }));
        List<SignInOutcome> out = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(out));
        assertEquals(List.of(Network.INSTAGRAM), prepared);
        List<String> ig = requestsTo("instagram");
        assertEquals(1, ig.stream().filter(r -> r.startsWith("POST /instagram/_matrix/provision/v3/login/start/instagram")).count(), ig.toString());
        List<String> submits = ig.stream().filter(r -> r.contains("/v3/login/step/")).toList();
        assertEquals(1, submits.size(), ig.toString());
        String body = submits.get(0).substring(submits.get(0).indexOf('{'));
        assertEquals(IG, new com.fasterxml.jackson.databind.ObjectMapper().readValue(body, Map.class));
        assertEquals(List.of(Network.INSTAGRAM), finished, "the bridge's accounts are read again");
        assertEquals(out, s.outcomes());
    }

    @Test
    void anAccountAlreadyHereIsLeftAlone() throws Exception {
        answer("instagram", "/v3/whoami", "{\"logins\":[{\"id\":\"4242\",\"state\":{\"state_event\":\"CONNECTED\"}}]}");
        SharedSignIn s = signIn();
        List<SignInOutcome> told = new CopyOnWriteArrayList<>();
        s.listen(told::add);
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertTrue(requestsTo("instagram").stream().noneMatch(r -> r.contains("/login/")), requests.toString());
        assertEquals(List.of(), told);
        assertEquals(List.of(), s.outcomes());
    }

    @Test
    void onlyTheFieldsTheStepAsksForAreSent() throws Exception {
        SharedSignIn s = signIn();
        // Facebook's own flow field never reaches a step either, nor a field the step doesn't ask for.
        answer("facebook", "/v3/whoami", "{\"logins\":[]}");
        answer("facebook", "/v3/login/flows", "{\"flows\":[{\"id\":\"messenger\",\"name\":\"Messenger\",\"description\":\"\"}]}");
        answer("facebook", "/v3/login/start/messenger", """
                {"login_id":"F1","type":"cookies","step_id":"fi.mau.meta.cookies","cookies":{"url":"https://www.messenger.com/","fields":[
                 {"id":"xs","required":true,"sources":[]},{"id":"c_user","required":true,"sources":[]}]}}""");
        answer("facebook", "/v3/login/step/F1/fi.mau.meta.cookies/cookies", COMPLETE);
        Map<String, String> fb = Map.of("xs", "fb-xs-1", "c_user", "777", "datr", "fb-datr-1", "flow", "messenger");
        List<SignInOutcome> out = s.signIn(List.of(session("facebook", "777", fb))).get();
        assertEquals(List.of("MESSENGER 777 SIGNED_IN"), states(out));
        String submit = requestsTo("facebook").stream().filter(r -> r.contains("/v3/login/step/")).findFirst().orElseThrow();
        assertEquals(Map.of("xs", "fb-xs-1", "c_user", "777"),
                new com.fasterxml.jackson.databind.ObjectMapper().readValue(submit.substring(submit.indexOf('{')), Map.class));
    }

    @Test
    void expiredValuesFailAndSaySignInAgain() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403,
                "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Your session expired\"}");
        SharedSignIn s = signIn();
        List<SignInOutcome> out = s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(List.of(new SignInOutcome(Network.INSTAGRAM, "4242", State.FAILED, "Your session expired")), out);
        assertTrue(requestsTo("instagram").stream().anyMatch(r -> r.startsWith("POST /instagram/_matrix/provision/v3/login/cancel/L1")),
                requests.toString());
    }

    @Test
    void aBridgeMessageThatRepeatsAValueNeverShowsIt() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403,
                "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"bad sessionid ig-sess-7731\"}");
        List<SignInOutcome> out = signIn().signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(State.FAILED, out.get(0).state());
        assertFalse(String.valueOf(out.get(0).why()).contains("ig-sess-7731"), out.get(0).why());
    }

    @Test
    void aStepOnlyAPersonCanDoFailsWithoutWaiting() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", """
                {"login_id":"L1","type":"display_and_wait","step_id":"fi.mau.meta.wait","instructions":"Approve it on your phone",
                 "display_and_wait":{"type":"nothing"}}""");
        answer("slack", "/v3/whoami", "{\"logins\":[]}");
        answer("slack", "/v3/login/flows", "{\"flows\":[{\"id\":\"token\",\"name\":\"Token\",\"description\":\"\"}]}");
        answer("slack", "/v3/login/start/token", """
                {"login_id":"S1","type":"cookies","step_id":"fi.mau.slack.login.enter_auth_token","cookies":{"url":"https://slack.com/","fields":[
                 {"id":"auth_token","required":true,"sources":[]},{"id":"cookie_token","required":true,"sources":[]}]}}""");
        answer("slack", "/v3/login/step/S1/fi.mau.slack.login.enter_auth_token/cookies", """
                {"login_id":"S1","type":"user_input","step_id":"fi.mau.slack.login.code","instructions":"Enter the code we emailed you",
                 "user_input":{"fields":[{"type":"2fa_code","id":"code","name":"Code"}]}}""");
        List<SignInOutcome> out = signIn().signIn(List.of(session("instagram", "4242", IG),
                session("slack", "T9", Map.of("auth_token", "xoxc-made-up", "cookie_token", "xoxd-made-up")))).get();
        assertEquals(List.of("INSTAGRAM 4242 FAILED", "SLACK T9 FAILED"), states(out));
        assertEquals("Enter the code we emailed you", out.get(1).why());
        assertTrue(requests.stream().noneMatch(r -> r.contains("display_and_wait") || r.contains("login.code")), requests.toString());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/instagram/_matrix/provision/v3/login/cancel/L1")), requests.toString());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/slack/_matrix/provision/v3/login/cancel/S1")), requests.toString());
    }

    @Test
    void xWaitsForThePinThePersonTypesAndFinishes() throws Exception {
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", COMPLETE);
        SharedSignIn s = signIn();
        List<SignInOutcome> out = s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(List.of("X 99 NEEDS_PIN"), states(out));
        assertTrue(requests.stream().noneMatch(r -> r.contains("/login/cancel/")), "the started login waits: " + requests);
        int before = requests.size();
        assertEquals(List.of(), s.signIn(List.of(session("twitter", "99", X_VALUES))).get(), "while it waits, nothing starts again");
        assertEquals(before, requests.size());
        SignInOutcome done = s.submitPin(Network.X, "99", "1234").get();
        assertEquals(State.SIGNED_IN, done.state());
        assertTrue(requests.stream().anyMatch(r -> r.contains(
                "/twitter/_matrix/provision/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input {\"pin\":\"1234\"}")), requests.toString());
        assertEquals(List.of("X 99 SIGNED_IN"), states(s.outcomes()));
    }

    @Test
    void aWrongPinSaysWhyAndLetsThePersonTryAgain() throws Exception {
        xAsksForThePin();
        answerInTurn("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input",
                "403 {\"errcode\":\"M_FORBIDDEN\",\"error\":\"Wrong PIN 1111, 9 tries left\"}", COMPLETE);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        SignInOutcome wrong = s.submitPin(Network.X, "99", "1111").get();
        assertEquals(State.NEEDS_PIN, wrong.state());
        assertEquals("Wrong PIN …, 9 tries left", wrong.why(), "the bridge's words, the PIN taken out");
        assertEquals(State.SIGNED_IN, s.submitPin(Network.X, "99", "2222").get().state());
        assertTrue(requests.stream().noneMatch(r -> r.contains("/login/cancel/")), requests.toString());
    }

    @Test
    void anExpiredPinStepStartsAgainFromTheVaultsValues() throws Exception {
        xAsksForThePin();
        answerInTurn("twitter", "/v3/login/start/cookies", xCookies("T1"), xCookies("T2"));
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", 404,
                "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"Login not found\"}");
        answer("twitter", "/v3/login/step/T2/fi.mau.twitter.login.enter_cookies/cookies", xPin("T2"));
        answer("twitter", "/v3/login/step/T2/fi.mau.twitter.login.juicebox_pin/user_input", COMPLETE);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.SIGNED_IN, s.submitPin(Network.X, "99", "1234").get().state());
        assertEquals(2, requestsTo("twitter").stream().filter(r -> r.contains("/v3/login/start/cookies")).count(), requests.toString());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/step/T2/fi.mau.twitter.login.juicebox_pin/user_input {\"pin\":\"1234\"}")),
                requests.toString());
    }

    @Test
    void aPinThatIsntFourDigitsIsNeverSent() throws Exception {
        xAsksForThePin();
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        int before = requests.size();
        for (String pin : List.of("12a4", "123", "12345", "1234\n", "١٢٣٤")) {
            assertEquals(State.NEEDS_PIN, s.submitPin(Network.X, "99", pin).get().state(), pin);
        }
        assertEquals(before, requests.size(), requests.toString());
    }

    @Test
    void cancellingThePinCancelsTheLogin() throws Exception {
        xAsksForThePin();
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        assertEquals(State.FAILED, s.cancelPin(Network.X, "99").get().state());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/twitter/_matrix/provision/v3/login/cancel/T1")), requests.toString());
        int before = requests.size();
        assertEquals(State.FAILED, s.submitPin(Network.X, "99", "1234").get().state(), "nothing waits any more");
        assertEquals(before, requests.size());
    }

    @Test
    void noPinIsEverLogged() throws Exception {
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", 403,
                "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Wrong PIN 4821\"}");
        PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        SignInOutcome o;
        try (PrintStream captured = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            SharedSignIn s = signIn();
            s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
            o = s.submitPin(Network.X, "99", "4821").get();
        } finally {
            System.setErr(was);
        }
        assertFalse((err.toString(StandardCharsets.UTF_8) + o).contains("4821"), err.toString(StandardCharsets.UTF_8) + o);
    }

    @Test
    void aPinTheBridgeRepeatsInAStepOnlyThePersonCanDoNeverShows() throws Exception {
        xAsksForThePin();
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", """
                {"login_id":"T1","type":"display_and_wait","step_id":"fi.mau.twitter.wait","instructions":"PIN 4821 taken, approve it on your phone",
                 "display_and_wait":{"type":"nothing"}}""");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        SignInOutcome o = s.submitPin(Network.X, "99", "4821").get();
        assertEquals(State.FAILED, o.state());
        assertEquals("PIN … taken, approve it on your phone", o.why(), "the bridge's words, the PIN taken out");
    }

    @Test
    void aBridgeThatDidntStartIsTriedAgainNextTime() throws Exception {
        int[] tries = {0};
        SharedSignIn s = signIn(n -> {
            if (tries[0]++ == 0) throw new java.io.IOException("download failed");
        }, (n, c) -> "", Duration.ofDays(365));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(session("instagram", "4242", IG))).get()));
        now.set(now.get().plus(Retry.FIRST));
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(s.signIn(List.of(session("instagram", "4242", IG))).get()),
                "not the values' fault: the same values go again, a minute later");
    }

    @Test
    void anAccountSignedInOrFoundHereIsNotAskedAgainForTheSameValues() throws Exception {
        SharedSignIn s = signIn();
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(s.signIn(List.of(session("instagram", "4242", IG))).get()));
        answer("slack", "/v3/whoami", "{\"logins\":[{\"id\":\"T9\",\"state\":{\"state_event\":\"CONNECTED\"}}]}");
        Map<String, String> slack = Map.of("auth_token", "xoxc-made-up", "cookie_token", "xoxd-made-up");
        assertEquals(List.of(), s.signIn(List.of(session("slack", "T9", slack))).get(), "already here");
        int asked = requests.size();
        int readied = prepared.size();
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG), session("slack", "T9", slack))).get());
        assertEquals(asked, requests.size(), "each round hands them again: nothing asked of the bridges " + requests);
        assertEquals(readied, prepared.size(), "nor a bridge readied");
    }

    @Test
    void aRetryOfAFailedAccountDoesntSayItsSigningInAgain() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 502, "<html>bad gateway</html>");
        SharedSignIn s = signIn();
        List<String> told = new CopyOnWriteArrayList<>();
        s.listen(o -> told.add(o.state().name()));
        s.signIn(List.of(session("instagram", "4242", IG))).get();
        now.set(now.get().plus(Retry.FIRST));
        s.signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(List.of("SIGNING_IN", "FAILED", "FAILED"), told, "its line stays failed while it's tried again");
    }

    @Test
    void aSecondFailureWaitsLongerBeforeTheNextTry() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 502, "<html>bad gateway</html>");
        SharedSignIn s = signIn();
        List<SharedSession> ig = List.of(session("instagram", "4242", IG));
        s.signIn(ig).get();
        assertEquals(1, prepared.size());
        now.set(now.get().plusSeconds(30));
        assertEquals(List.of(), s.signIn(ig).get(), "not yet: a minute after the first failure");
        assertEquals(1, prepared.size(), "the bridge isn't readied every round");
        now.set(AT.plus(Retry.FIRST));
        s.signIn(ig).get();
        assertEquals(2, prepared.size(), "a minute later: tried again");
        Instant second = now.get();
        now.set(second.plus(Retry.FIRST));
        assertEquals(List.of(), s.signIn(ig).get(), "after a second failure a minute isn't enough");
        assertEquals(2, prepared.size());
        now.set(second.plus(Retry.FIRST.multipliedBy(2)));
        s.signIn(ig).get();
        assertEquals(3, prepared.size(), "two minutes after it");
    }

    @Test
    void aBridgesServerErrorIsNeverKeptAsARefusal() throws Exception {
        for (String[] error : List.of(new String[] {"500", "{\"errcode\":\"M_UNKNOWN\",\"error\":\"Internal error\"}"},
                new String[] {"502", ""})) {
            answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", Integer.parseInt(error[0]), error[1]);
            now.set(now.get().plus(Duration.ofDays(1))); // past any wait
            assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(signIn().signIn(List.of(session("instagram", "4242", IG))).get()), error[0]);
            assertNull(app.unichat.settings.Settings.get().getString(REFUSED), error[0] + ": the bridge's trouble, not the values'");
            int asked = requests.size();
            now.set(now.get().plus(Duration.ofDays(1)));
            assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(signIn().signIn(List.of(session("instagram", "4242", IG))).get()),
                    error[0] + ": the next launch tries them again");
            assertTrue(requests.size() > asked, requests.toString());
        }
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 401, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Session expired\"}");
        now.set(now.get().plus(Duration.ofDays(1)));
        signIn().signIn(List.of(session("instagram", "4242", IG))).get();
        assertTrue(String.valueOf(app.unichat.settings.Settings.get().getString(REFUSED)).contains("instagram/4242"), "a 4xx is the values'");
    }

    @Test
    void aRateLimitOrATimeoutIsNeverKeptAsARefusal() throws Exception {
        for (int status : List.of(429, 408)) {
            answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", status, "{\"errcode\":\"M_LIMIT_EXCEEDED\",\"error\":\"slow down\"}");
            now.set(now.get().plus(Duration.ofDays(1)));
            SharedSignIn s = signIn();
            assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(session("instagram", "4242", IG))).get()), Integer.toString(status));
            assertNull(app.unichat.settings.Settings.get().getString(REFUSED), status + ": the bridge's trouble, not the values'");
            int asked = requests.size();
            now.set(now.get().plus(Retry.FIRST));
            s.signIn(List.of(session("instagram", "4242", IG))).get();
            assertTrue(requests.size() > asked, status + ": tried again after the wait");
        }
    }

    /**
     * mautrix-discord v0.7.7's own replies to {@code login-token} (commands.go {@code fnLoginToken}; its discordgo, beeper's
     * fork 8051e14a4471 over coder/websocket v1.8.14, reports Discord's close 4004 "Authentication failed." so): only
     * "Invalid token" and a close with 4004 refuse the token; any other reply is tried again.
     */
    @Test
    void discordsBotRefusesATokenOnlyWhenItSaysSo() throws Exception {
        String[] reply = {""};
        SharedSignIn.BotQuery bot = (n, c) -> c.equals("ping") ? "You're not logged in" : reply[0];
        List<SharedSession> dc = List.of(session("discord", "1234567890", Map.of("token", TOKEN)));
        for (String other : List.of("Error connecting to Discord: dial tcp: i/o timeout",
                "Error connecting to Discord: failed to get reader: received close frame: status = StatusCode(4013) and reason = \"Invalid intent(s).\"",
                "Failed to log in: 401: Unauthorized", "You're already logged in")) {
            reply[0] = "Connecting to Discord as user ID 1234567890\n" + other;
            now.set(now.get().plus(Duration.ofDays(1)));
            assertEquals(List.of("DISCORD 1234567890 FAILED"), states(signIn(bot, Duration.ofDays(365)).signIn(dc).get()));
            assertNull(app.unichat.settings.Settings.get().getString(REFUSED), "tried again: " + other);
        }
        for (String refused : List.of("Invalid token", "Connecting to Discord as user ID 1234567890\nError connecting to Discord: "
                + "failed to get reader: received close frame: status = StatusCode(4004) and reason = \"Authentication failed.\"")) {
            app.unichat.settings.Settings.get().set(REFUSED, null);
            reply[0] = refused;
            now.set(now.get().plus(Duration.ofDays(1)));
            assertEquals(List.of("DISCORD 1234567890 FAILED"), states(signIn(bot, Duration.ofDays(365)).signIn(dc).get()));
            assertTrue(String.valueOf(app.unichat.settings.Settings.get().getString(REFUSED)).contains("discord/1234567890"), "refused: " + refused);
        }
    }

    @Test
    void aPinTheBridgeRepeatsWhenTheLoginStartsAgainNeverShows() throws Exception {
        xAsksForThePin();
        answerInTurn("twitter", "/v3/login/start/cookies", xCookies("T1"), xCookies("T2"));
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", 404,
                "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"Login not found\"}");
        answer("twitter", "/v3/login/step/T2/fi.mau.twitter.login.enter_cookies/cookies", 403,
                "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"Refused after PIN 4821\"}");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        SignInOutcome o = s.submitPin(Network.X, "99", "4821").get();
        assertEquals(State.FAILED, o.state());
        assertEquals("Refused after PIN …", o.why(), "the bridge's words, the PIN taken out");
    }

    private long startsOf(String bridge, String flow) {
        return requests.stream().filter(r -> r.startsWith("POST /" + bridge + "/_matrix/provision/v3/login/start/" + flow)).count();
    }

    /**
     * A 5xx when the PIN made the login start again (its step had expired): nothing waits any more, so the line says
     * FAILED (not NEEDS_PIN, whose next PIN would find nothing) and it's tried again as any failure that isn't the values'.
     */
    @Test
    void aServerErrorWhenThePinStartsTheLoginAgainFailsAndIsTriedAgain() throws Exception {
        xAsksForThePin();
        answerInTurn("twitter", "/v3/login/start/cookies", xCookies("T1"), "502 <html>bad gateway</html>", xCookies("T3"));
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", 404,
                "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"Login not found\"}");
        answer("twitter", "/v3/login/step/T3/fi.mau.twitter.login.enter_cookies/cookies", xPin("T3"));
        SharedSignIn s = signIn();
        SharedSession x = session("twitter", "99", X_VALUES);
        assertEquals(List.of("X 99 NEEDS_PIN"), states(s.signIn(List.of(x)).get()));
        assertEquals(State.FAILED, s.submitPin(Network.X, "99", "4821").get().state(), "nothing waits for a PIN");
        assertEquals(List.of("X 99 FAILED"), states(s.outcomes()));
        assertEquals(List.of(), s.signIn(List.of(x)).get(), "not before its wait");
        now.set(AT.plus(Retry.FIRST));
        assertEquals(List.of("X 99 NEEDS_PIN"), states(s.signIn(List.of(x)).get()), "tried again after it, waiting for the PIN again");
        assertEquals(3, startsOf("twitter", "cookies"));
    }

    /** A failure's wait goes with the values it was for: other values, a sign-in or the vault no longer carrying it. */
    @Test
    void aFailuresWaitIsDroppedWhenItsValuesChangeItSignsInOrTheVaultDropsIt() throws Exception {
        answer("instagram", "/v3/login/start/instagram", 502, "<html>bad gateway</html>");
        SharedSignIn s = signIn();
        SharedSession first = session("instagram", "4242", IG);
        Map<String, String> other = new java.util.HashMap<>(IG);
        other.put("sessionid", "ig-sess-8842");
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(first)).get()));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(session("instagram", "4242", other))).get()), "other values");
        now.set(AT.plusSeconds(10));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(first)).get()), "the first values' wait went with them");
        assertEquals(3, startsOf("instagram", "instagram"));

        s.signedInHere(Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "CONNECTED"))); // signed in by hand
        now.set(AT.plusSeconds(20));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(first)).get()), "signed in: its wait went");
        assertEquals(4, startsOf("instagram", "instagram"));

        s.carried(java.util.Set.of()); // the vault no longer carries it
        now.set(AT.plusSeconds(30));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(first)).get()), "dropped from the vault: its wait went");
        assertEquals(5, startsOf("instagram", "instagram"));
    }

    @Test
    void refusedValuesAreRememberedAcrossLaunches() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"expired\"}");
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(signIn().signIn(List.of(session("instagram", "4242", IG))).get()));
        int asked = requests.size();
        SharedSignIn next = signIn(); // the next launch, over the same setting
        List<SignInOutcome> told = new CopyOnWriteArrayList<>();
        next.listen(told::add);
        assertEquals(List.of(), next.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(asked, requests.size(), "nothing asked of the bridge " + requests);
        assertEquals(List.of(), told, "nothing told again");
        String kept = String.valueOf(app.unichat.settings.Settings.get().getString(REFUSED));
        assertFalse(kept.contains("ig-sess-7731"), "only a hash is kept: " + kept);
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", COMPLETE);
        Map<String, String> renewed = new java.util.HashMap<>(IG);
        renewed.put("sessionid", "ig-sess-8842");
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(next.signIn(List.of(session("instagram", "4242", renewed))).get()));
        assertEquals("null", String.valueOf(app.unichat.settings.Settings.get().getString(REFUSED)), "signed in: forgotten");
    }

    @Test
    void anErrorAfterTheLoginStartedCancelsIt() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 502, "<html>bad gateway</html>");
        List<SignInOutcome> out = signIn().signIn(List.of(session("instagram", "4242", IG))).get();
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(out));
        assertTrue(requests.stream().anyMatch(r -> r.contains("/instagram/_matrix/provision/v3/login/cancel/L1")), requests.toString());
    }

    @Test
    void stoppingMidSignInEndsItsLine() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        SharedSignIn s = signIn((n, c) -> {
            if (c.equals("ping")) return "You're not logged in";
            asked.countDown();
            never.await();
            return "Successfully logged in as @someone";
        }, Duration.ofDays(365));
        List<String> told = new CopyOnWriteArrayList<>();
        s.listen(o -> told.add(o.network() + " " + o.state()));
        var running = s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN))));
        asked.await();
        s.stop();
        running.get();
        assertEquals(List.of("DISCORD SIGNING_IN", "DISCORD FAILED"), told);
        assertEquals(List.of("DISCORD 1234567890 FAILED"), states(s.outcomes()));
        assertEquals(State.FAILED, s.submitPin(Network.X, "99", "1234").get().state(), "a PIN after the end runs nothing");
    }

    @Test
    void aFailedLineBecomesSignedInWhenTheBridgeListsTheAccount() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"expired\"}");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("instagram", "4242", IG))).get();
        List<SignInOutcome> told = new CopyOnWriteArrayList<>();
        s.listen(told::add);
        s.signedInHere(Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "CONNECTED")));
        assertEquals(List.of(new SignInOutcome(Network.INSTAGRAM, "4242", State.SIGNED_IN, null, "Ana")), s.outcomes());
        assertEquals(s.outcomes(), told);
        s.signedInHere(Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "CONNECTED")));
        assertEquals(1, told.size(), "told once");
    }

    @Test
    void aLoginTheBridgeSaysIsBrokenDoesntCountAsHere() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"expired\"}");
        SharedSignIn s = signIn();
        s.signIn(List.of(session("instagram", "4242", IG))).get();
        s.signedInHere(Network.INSTAGRAM, List.of(new BridgeProtocol.Login("4242", "Ana", "BAD_CREDENTIALS")));
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.outcomes()));
    }

    @Test
    void anAccountSignedInIsCalledByItsNameWhereTheBridgeGivesOne() throws Exception {
        answerInTurn("instagram", "/v3/whoami", "{\"logins\":[]}", "{\"logins\":[{\"id\":\"4242\",\"name\":\"Ana\"}]}");
        SharedSignIn s = signIn((n, c) -> c.equals("ping") ? "You're not logged in" : "Successfully logged in as @someone", Duration.ofDays(365));
        List<SignInOutcome> out = s.signIn(List.of(session("instagram", "4242", IG),
                session("discord", "1234567890", Map.of("token", TOKEN)))).get();
        assertEquals("Ana", out.get(0).name());
        assertEquals("@someone", out.get(1).name());
    }
    @Test
    void metasHistoryPinIsSkippedEmpty() throws Exception {
        answer("facebook", "/v3/whoami", "{\"logins\":[]}");
        answer("facebook", "/v3/login/flows", "{\"flows\":[{\"id\":\"facebook\",\"name\":\"Facebook\",\"description\":\"\"}]}");
        answer("facebook", "/v3/login/start/facebook", """
                {"login_id":"F1","type":"cookies","step_id":"fi.mau.meta.cookies","cookies":{"url":"https://www.facebook.com/","fields":[
                 {"id":"xs","required":true,"sources":[]},{"id":"c_user","required":true,"sources":[]},{"id":"datr","required":true,"sources":[]}]}}""");
        answer("facebook", "/v3/login/step/F1/fi.mau.meta.cookies/cookies", """
                {"login_id":"F1","type":"user_input","step_id":"fi.mau.meta.history_pin","instructions":"Backup PIN",
                 "user_input":{"fields":[{"type":"password","id":"pin","name":"PIN","optional":true}]}}""");
        answer("facebook", "/v3/login/step/F1/fi.mau.meta.history_pin/user_input", COMPLETE);
        List<SignInOutcome> out = signIn().signIn(List.of(session("facebook", "777",
                Map.of("xs", "fb-xs-1", "c_user", "777", "datr", "fb-datr-1")))).get();
        assertEquals(List.of("MESSENGER 777 SIGNED_IN"), states(out));
        assertTrue(requests.stream().anyMatch(r -> r.contains("history_pin/user_input {\"pin\":\"\"}")), requests.toString());
    }

    @Test
    void theSameFailedValuesAreNotTriedAgain() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403, "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"expired\"}");
        SharedSignIn s = signIn();
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.signIn(List.of(session("instagram", "4242", IG))).get()));
        int before = requests.size();
        assertEquals(List.of(), s.signIn(List.of(session("instagram", "4242", IG))).get());
        assertEquals(before, requests.size(), "nothing asked of the bridge for values that already failed");
        assertEquals(List.of("INSTAGRAM 4242 FAILED"), states(s.outcomes()), "the failure stays shown");
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", COMPLETE);
        Map<String, String> renewed = new java.util.HashMap<>(IG);
        renewed.put("sessionid", "ig-sess-8842");
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(s.signIn(List.of(session("instagram", "4242", renewed))).get()));
        assertEquals(List.of("INSTAGRAM 4242 SIGNED_IN"), states(s.outcomes()));
    }

    @Test
    void discordGoesThroughTheBotsLoginToken() throws Exception {
        SharedSignIn s = signIn((n, c) -> {
            botCommands.add(n + " " + c);
            return c.equals("ping") ? "You're not logged in" : "Successfully logged in as @someone";
        }, Duration.ofDays(365));
        List<SignInOutcome> out = s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN)))).get();
        assertEquals(List.of("DISCORD 1234567890 SIGNED_IN"), states(out));
        assertEquals(List.of("DISCORD ping", "DISCORD login-token user " + TOKEN), botCommands);
        assertEquals(List.of(), requests, "legacy Discord has no login API");
    }

    @Test
    void discordWithNoReplyInTimeFails() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        CountDownLatch asked = new CountDownLatch(1);
        SharedSignIn s = signIn((n, c) -> {
            botCommands.add(c);
            if (c.equals("ping")) return "You're not logged in";
            asked.countDown();
            never.await(); // the bot never answers: the wait ends it
            return "Successfully logged in as @someone";
        }, Duration.ZERO);
        List<SignInOutcome> out = s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN)))).get();
        assertEquals(List.of("DISCORD 1234567890 FAILED"), states(out));
        asked.await(); // the token is sent all the same: only the wait for its reply ended
        assertEquals(1, botCommands.stream().filter(c -> c.startsWith("login-token")).count());
    }

    @Test
    void discordAlreadySignedInHereIsLeftAlone() throws Exception {
        SharedSignIn s = signIn((n, c) -> {
            botCommands.add(c);
            return "You're logged in as @me (`1234567890`)";
        }, Duration.ofDays(365));
        assertEquals(List.of(), s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN)))).get());
        assertEquals(List.of("ping"), botCommands);
    }

    @Test
    void aTokenThatIsntOneNeverReachesTheBot() throws Exception {
        SharedSignIn s = signIn();
        List<SignInOutcome> out = s.signIn(List.of(session("discord", "1234567890", Map.of("token", "abc\n!discord logout")))).get();
        assertEquals(List.of("DISCORD 1234567890 FAILED"), states(out));
        assertEquals(List.of(), botCommands);
        assertEquals(List.of(), prepared, "nothing is even prepared for values refused");
    }

    @Test
    void aValueWithALineBreakIsRefusedAndNothingIsSubmitted() throws Exception {
        Map<String, String> broken = new java.util.HashMap<>(IG);
        broken.put("sessionid", "ig-sess\nds_user_id=1");
        Map<String, String> semicolon = new java.util.HashMap<>(IG);
        semicolon.put("csrftoken", "a;b");
        List<SignInOutcome> out = signIn().signIn(List.of(session("instagram", "4242", broken), session("instagram", "4243", semicolon))).get();
        assertEquals(List.of("INSTAGRAM 4242 FAILED", "INSTAGRAM 4243 FAILED"), states(out));
        assertEquals(List.of(), requests);
    }

    @Test
    void googleMessagesAndDeviceNetworksAreNeverSignedIn() throws Exception {
        SharedSignIn s = signIn();
        List<SignInOutcome> out = s.signIn(List.of(session("gmessages", "g1", Map.of("token", "x")),
                session("whatsapp", "w1", Map.of("token", "y")), session("telegram", "t1", Map.of("token", "z")))).get();
        assertEquals(List.of(), out);
        assertEquals(List.of(), requests);
        assertEquals(List.of(), prepared);
        assertEquals(List.of(), botCommands);
    }

    @Test
    void aBridgeThatWontPrepareFailsThatOneAndTheOthersGoOn() throws Exception {
        SharedSignIn s = signIn(n -> {
                    if (n == Network.X) throw new java.io.IOException("download failed");
                }, (n, c) -> "", Duration.ofDays(365));
        List<SignInOutcome> out = s.signIn(List.of(session("twitter", "99", Map.of("ct0", "x-ct0-1", "auth_token", "x-auth-1")),
                session("instagram", "4242", IG))).get();
        assertEquals(List.of("X 99 FAILED", "INSTAGRAM 4242 SIGNED_IN"), states(out));
        assertEquals(List.of(), requestsTo("twitter"));
    }

    @Test
    void eachOutcomeIsToldAsItHappens() throws Exception {
        SharedSignIn s = signIn((n, c) -> c.equals("ping") ? "You're not logged in" : "Successfully logged in as @someone", Duration.ofDays(365));
        List<String> told = new CopyOnWriteArrayList<>();
        s.listen(o -> told.add(o.network() + " " + o.state()));
        s.signIn(List.of(session("instagram", "4242", IG), session("discord", "1234567890", Map.of("token", TOKEN)))).get();
        assertEquals(List.of("INSTAGRAM SIGNING_IN", "INSTAGRAM SIGNED_IN", "DISCORD SIGNING_IN", "DISCORD SIGNED_IN"), told);
    }

    @Test
    void aSignedInOutcomeReadsTheAccountsAgainAndEveryOneSaysTheyChanged() {
        List<Network> finished = new ArrayList<>();
        int[] changed = {0};
        var told = SharedSignIn.told(finished::add, () -> changed[0]++);
        told.accept(new SignInOutcome(Network.SLACK, "a", State.SIGNING_IN, null));
        told.accept(new SignInOutcome(Network.SLACK, "a", State.FAILED, null));
        told.accept(new SignInOutcome(Network.SLACK, "a", State.SIGNED_IN, null));
        assertEquals(List.of(Network.SLACK), finished);
        assertEquals(3, changed[0]);
    }

    @Test
    void noValueIsEverLogged() throws Exception {
        answer("instagram", "/v3/login/step/L1/fi.mau.meta.cookies/cookies", 403,
                "{\"errcode\":\"M_FORBIDDEN\",\"error\":\"bad sessionid ig-sess-7731\"}");
        PrintStream was = System.err; // NOPMD: CloseResource, the JVM's own stderr, put back below
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        List<SignInOutcome> out;
        try (PrintStream captured = new PrintStream(err, true, StandardCharsets.UTF_8)) {
            System.setErr(captured);
            SharedSignIn s = signIn((n, c) -> c.equals("ping") ? "You're not logged in" : "Invalid token " + TOKEN, Duration.ofDays(365));
            out = s.signIn(List.of(session("instagram", "4242", IG), session("discord", "1234567890", Map.of("token", TOKEN)),
                    session("instagram", "4243", Map.of("sessionid", "ig-sess\n7731")))).get();
        } finally {
            System.setErr(was);
        }
        String logged = err.toString(StandardCharsets.UTF_8) + out;
        assertEquals(3, out.size());
        for (String v : List.of(TOKEN, "ig-sess-7731", "ig-csrf-5520", "ig-mid-9001", "ig-did-1234", "ig-sess\n7731")) {
            assertFalse(logged.contains(v), "a value reached the log or an outcome: " + logged);
        }
    }
}
