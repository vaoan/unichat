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
    private final List<String> botCommands = new CopyOnWriteArrayList<>();
    private final List<Network> prepared = new CopyOnWriteArrayList<>();

    @BeforeEach
    void fakeBridges() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(ex.getRequestMethod() + " " + path + " " + body);
            String[] a = answers.getOrDefault(path, new String[] {"404", "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"no\"}"});
            byte[] b = a[1].getBytes(StandardCharsets.UTF_8);
            ex.sendResponseHeaders(Integer.parseInt(a[0]), b.length);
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

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private void answer(String bridge, String path, String body) {
        answer(bridge, path, 200, body);
    }

    private void answer(String bridge, String path, int status, String body) {
        answers.put("/" + bridge + "/_matrix/provision" + path, new String[] {Integer.toString(status), body});
    }

    private List<String> requestsTo(String bridge) {
        return requests.stream().filter(r -> r.contains(" /" + bridge + "/")).toList();
    }

    private SharedSignIn signIn(SharedSignIn.BotQuery bot, Duration wait) {
        return new SharedSignIn(n -> new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/" + n.protocolId()
                + "/_matrix/provision", "syt_tok", "@yo:localhost"), prepared::add, bot, wait);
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
        answer("twitter", "/v3/whoami", "{\"logins\":[]}");
        answer("twitter", "/v3/login/flows", "{\"flows\":[{\"id\":\"cookies\",\"name\":\"Cookies\",\"description\":\"\"}]}");
        answer("twitter", "/v3/login/start/cookies", """
                {"login_id":"T1","type":"cookies","step_id":"fi.mau.twitter.login.enter_cookies","cookies":{"url":"https://x.com/","fields":[
                 {"id":"ct0","required":true,"sources":[]},{"id":"auth_token","required":true,"sources":[]}]}}""");
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.enter_cookies/cookies", """
                {"login_id":"T1","type":"user_input","step_id":"fi.mau.twitter.login.juicebox_pin","instructions":"Enter your X Chat PIN",
                 "user_input":{"fields":[{"type":"2fa_code","id":"pin","name":"PIN"}]}}""");
        List<SignInOutcome> out = signIn().signIn(List.of(session("instagram", "4242", IG),
                session("twitter", "99", Map.of("ct0", "x-ct0-1", "auth_token", "x-auth-1")))).get();
        assertEquals(List.of("INSTAGRAM 4242 FAILED", "X 99 FAILED"), states(out));
        assertEquals("Enter your X Chat PIN", out.get(1).why());
        assertTrue(requests.stream().noneMatch(r -> r.contains("display_and_wait") || r.contains("juicebox_pin")), requests.toString());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/instagram/_matrix/provision/v3/login/cancel/L1")), requests.toString());
        assertTrue(requests.stream().anyMatch(r -> r.contains("/twitter/_matrix/provision/v3/login/cancel/T1")), requests.toString());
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
        SharedSignIn s = new SharedSignIn(n -> new BridgeLogin("http://127.0.0.1:" + server.getAddress().getPort() + "/" + n.protocolId()
                + "/_matrix/provision", "syt_tok", "@yo:localhost"), n -> {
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
