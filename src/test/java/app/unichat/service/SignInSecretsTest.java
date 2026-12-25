package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.service.ScriptedBridgeSignIn.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the person types to sign in never comes back: not in a screen, a problem, a toast or the log. */
class SignInSecretsTest {
    static final String PASSWORD = "hunter2-Pa55word";
    static final String PHONE = "+573001234567";
    static final String LONG = PASSWORD + "-long-enough-x";

    @Test
    void aRefusedValueIsNeverRepeated() {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        svc.signIn = bridge;
        BridgeSignIn.Field password = new BridgeSignIn.Field("password", "password", "Password", "", null, false, "^.{20,}$", List.of());
        bridge.flows = List.of(new BridgeSignIn.Flow("password", "Password", ""));
        bridge.starts.put("password", step("user_input", "fi.mau.password", List.of(password, BridgeFlowRunTest.PHONE_FIELD), null, null));
        bridge.afterSubmit.add(new BridgeSignIn.BridgeLoginException("M_FORBIDDEN", "Wrong password " + LONG + " for " + PHONE));
        List<SignIns.View> shown = new CopyOnWriteArrayList<>();
        PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try (PrintStream caught = new PrintStream(log, true, StandardCharsets.UTF_8)) {
            System.setErr(caught);
            BridgeFlowRun run = new BridgeFlowRun(Network.WHATSAPP, svc, Runnable::run, shown::add, () -> { }, () -> { },
                    new CookieSources(Network.WHATSAPP, BrowserSignIn.NONE, false, Runnable::run));
            run.begin();
            run.submit(Map.of("password", "short", "phone_number", PHONE)); // refused by the bridge's pattern
            run.submit(Map.of("password", LONG, "phone_number", "4455")); // the phone refused
            run.submit(Map.of("password", LONG, "phone_number", "+57 300 123 4567")); // sent, and the bridge's answer repeats both
            bridge.starts.put("password", step("user_input", "fi.mau.password", List.of(BridgeFlowRunTest.PHONE_FIELD,
                    new BridgeSignIn.Field("password", "password", "Password", "", null, false, null, List.of())), null, null));
            run.choose("retry");
        } finally {
            System.setErr(err);
        }
        String seen = shown.toString() + log.toString(StandardCharsets.UTF_8);
        assertTrue(shown.stream().anyMatch(v -> !v.problem().isEmpty()), "refusals were shown");
        for (String secret : List.of(PASSWORD, "short", PHONE, "4455")) {
            assertFalse(seen.contains(secret), "\"" + secret + "\" came back: " + seen);
        }
    }

    @Test
    void aBridgesMessageRepeatingAValueHasItHidden() {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        svc.signIn = bridge;
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", ""));
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(BridgeFlowRunTest.PHONE_FIELD), null, null));
        bridge.afterSubmit.add(new BridgeSignIn.BridgeLoginException("M_FORBIDDEN", "Number " + PHONE + " is banned"));
        List<SignIns.View> shown = new CopyOnWriteArrayList<>();
        BridgeFlowRun run = new BridgeFlowRun(Network.WHATSAPP, svc, Runnable::run, shown::add, () -> { }, () -> { },
                new CookieSources(Network.WHATSAPP, BrowserSignIn.NONE, false, Runnable::run));
        run.begin();
        run.submit(Map.of("phone_number", "+57 300 123 4567"));
        String problem = shown.getLast().problem();
        assertTrue(problem.contains("Number … is banned"), problem);
        assertFalse(problem.contains(PHONE), problem);
    }

    @Test
    void noSecretReachesAWindowOrTheLog() throws Exception {
        String found = "found-s3cret-1";
        String inFile = "file-s3cret-2";
        String fromChrome = "chrome-s3cret-3";
        String window = "page" + System.nanoTime();
        BotPlayer svc = new BotPlayer(Network.INSTAGRAM);
        app.unichat.login.FakeBrowserSignIn browser = new app.unichat.login.FakeBrowserSignIn();
        browser.sessions = List.of(new app.unichat.api.BrowserSession("Firefox", "default",
                new app.unichat.api.SessionCookies(Network.INSTAGRAM, Map.of("sessionid", found, "csrftoken", found))));
        browser.cookieTxt = app.unichat.api.CookieTxtResult.ok(new app.unichat.api.SessionCookies(Network.INSTAGRAM, Map.of("sessionid", inFile, "csrftoken", inFile)));
        browser.installed = java.nio.file.Path.of("chrome");
        browser.chromeAnswer = Map.of("sessionid", fromChrome, "csrftoken", fromChrome);
        browser.letChromeAnswer();
        BrowserSignIn before = app.unichat.api.Core.browserSignIn();
        app.unichat.api.Core.use(browser);
        WindowViews.start(svc, WindowStates.shared(), new app.unichat.support.ManualLater(), java.time.Clock.systemUTC(), Runnable::run);
        List<String> heard = new CopyOnWriteArrayList<>();
        PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        // The server is closed first (last opened): it ends the events, which the client would wait for when closed.
        try (PrintStream caught = new PrintStream(log, true, StandardCharsets.UTF_8);
             java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build();
             app.unichat.wire.WireServer server = app.unichat.wire.WireServer.start(app.unichat.wire.CoreRoles.full(svc))) {
            System.setErr(caught);
            Page page = new Page(http, server, window, heard);
            page.listen();
            page.call("signIns", "start", "[\"INSTAGRAM\"]");
            page.call("signIns", "view", "[]");
            page.call("signIns", "choose", "[\"session:0\"]");
            page.call("window", "closeSheet", "[]");
            page.call("signIns", "start", "[\"INSTAGRAM\"]");
            String handle = page.upload("cookies.txt", "# Netscape HTTP Cookie File\n");
            page.call("signIns", "useCookieFile", "[" + com.fasterxml.jackson.databind.json.JsonMapper.builder().build().writeValueAsString(handle) + "]");
            page.call("window", "closeSheet", "[]");
            page.call("signIns", "start", "[\"INSTAGRAM\"]");
            page.call("signIns", "choose", "[\"chrome\"]");
            page.call("signIns", "view", "[]");
            page.call("window", "closeSheet", "[]");
        } finally {
            System.setErr(err);
            app.unichat.api.Core.use(before);
            WindowViews.forget(svc);
        }
        assertTrue(svc.sent().size() == 3 && svc.sent().get(0).contains(found) && svc.sent().get(1).contains(inFile)
                && svc.sent().get(2).contains(fromChrome), "each went to the bot: " + svc.sent().size());
        String seen = String.join("\n", heard) + log.toString(StandardCharsets.UTF_8);
        for (String secret : List.of(found, inFile, fromChrome)) {
            assertFalse(seen.contains(secret), secret + " reached the page or the log");
        }
    }

    /** A web page's side of the wire: its calls and what the core tells it, every byte kept. */
    private record Page(java.net.http.HttpClient http, app.unichat.wire.WireServer server, String window, List<String> heard) {
        private java.net.http.HttpRequest.Builder to(String path) {
            return java.net.http.HttpRequest.newBuilder(server.address().resolve(path)).header("Authorization", "Bearer " + server.token())
                    .header(app.unichat.wire.WireServer.CONTRACT, app.unichat.wire.Contract.CURRENT.toString()).header("X-Unichat-Window", window);
        }

        void listen() {
            var _ = http.sendAsync(to("events").GET().build(), java.net.http.HttpResponse.BodyHandlers.ofLines())
                    .thenAccept(r -> r.body().forEach(heard::add));
        }

        void call(String role, String method, String args) throws java.io.IOException, InterruptedException {
            String body = "{\"role\":\"" + role + "\",\"method\":\"" + method + "\",\"args\":" + args + "}";
            String answer = http.send(to("rpc").POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()).body();
            heard.add(answer);
            assertTrue(answer.contains("\"ok\":true"), role + "." + method + " → " + answer);
        }

        String upload(String name, String content) throws java.io.IOException, InterruptedException {
            String answer = http.send(to("upload").header(app.unichat.wire.WireServer.NAME, name)
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString(content)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body();
            heard.add(answer);
            return com.fasterxml.jackson.databind.json.JsonMapper.builder().build().readTree(answer).path("value").asText();
        }
    }
}
