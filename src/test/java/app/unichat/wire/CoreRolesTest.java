package app.unichat.wire;

import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every window gets every role the Java window has, and no window that isn't on this disk ever gets a generic method:
 * a setting by its key (one runs a command, another reads a secret), a folder of the core's, a program to start.
 */
class CoreRolesTest {
    @Test
    void aWindowGetsEveryOtherRole() {
        assertEquals(CoreRoles.full(new MockChatService(), null).keySet(), CoreRoles.window(new MockChatService(), null).keySet());
    }

    @Test
    void whatIsNeverServedIsTheGenericMethods() throws NoSuchMethodException {
        Class<?> p = app.unichat.api.Preferences.class;
        assertTrue(NeverServed.to(p, p.getMethod("getString", String.class)));
        assertTrue(NeverServed.to(p, p.getMethod("getString", String.class, String.class)));
        assertTrue(NeverServed.to(p, p.getMethod("set", String.class, String.class)));
        assertTrue(NeverServed.to(p, p.getMethod("setBool", String.class, boolean.class)));
        assertTrue(NeverServed.to(p, p.getMethod("dir")));
        assertFalse(NeverServed.to(p, p.getMethod("language")), "a typed one stays");
        assertFalse(NeverServed.to(p, p.getMethod("setTheme", app.unichat.api.Preferences.Theme.class)));
        Class<?> b = app.unichat.api.BrowserSignIn.class;
        assertTrue(NeverServed.to(b, b.getMethod("chrome", app.unichat.model.Network.class, app.unichat.api.BridgeSignIn.CookieParams.class,
                java.nio.file.Path.class)), "a program to start");
        assertFalse(NeverServed.to(b, b.getMethod("isCookieNetwork", app.unichat.model.Network.class)));
        Class<?> chat = app.unichat.service.ChatService.class;
        assertTrue(NeverServed.to(chat, chat.getMethod("markReadUpTo", String.class, String.class)), "another computer's read is the core's");
        assertFalse(NeverServed.to(chat, chat.getMethod("markRead", String.class)), "the person's stays");
    }

    @Test
    void noWindowIsEverServedAGenericMethod() throws java.io.IOException, InterruptedException {
        try (WireServer server = WireServer.start(CoreRoles.window(new MockChatService(), null));
             java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()) {
            for (String call : java.util.List.of("\"getString\",\"args\":[\"matrix.accessToken\"]",
                    "\"set\",\"args\":[\"stt.command\",\"touch /tmp/x\"]", "\"dir\",\"args\":[]")) {
                String body = "{\"role\":\"preferences\",\"method\":" + call + "}";
                String answer = http.send(java.net.http.HttpRequest.newBuilder(server.address().resolve("rpc"))
                        .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body();
                assertTrue(answer.contains("\"ok\":false") && answer.contains("No method"), call + " → " + answer);
            }
            String typed = http.send(java.net.http.HttpRequest.newBuilder(server.address().resolve("rpc"))
                    .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                    .POST(java.net.http.HttpRequest.BodyPublishers.ofString("{\"role\":\"preferences\",\"method\":\"language\",\"args\":[]}")).build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()).body();
            assertTrue(typed.contains("\"ok\":true"), typed);
        }
    }

    @Test
    void aCaptureNeverGoesIntoAFolderAWebWindowNames() {
        com.fasterxml.jackson.databind.JsonNode forwards = Contract.of(CoreRoles.full(new MockChatService())).path("roles").path("forwards");
        assertTrue(forwards.has("captureFiles"), "into the core's own folder: served " + forwards);
        assertFalse(forwards.has("saveCapture"), "into a folder by its handle: never served");
    }

    @Test
    void telegramsWiringBetweenComputersIsNeverServedNorInTheContract() {
        com.fasterxml.jackson.databind.JsonNode contract = Contract.of(CoreRoles.full(new MockChatService()));
        assertTrue(contract.path("handedOut").path("SignsInShared").has("outcomes"), contract.path("handedOut").path("SignsInShared").toString());
        assertFalse(contract.path("handedOut").path("SignsInShared").has("handOver"), "the core's own: never a window's to set");
        for (String type : java.util.List.of("HandoffBox", "HandoffRequest", "Handover")) {
            assertFalse(contract.path("handedOut").has(type) || contract.path("$defs").has(type), type + ": a login token's way, never a window's");
        }
    }

    /** The Java window in its own program, served under its reserved id, is never let go for room by tabs (review). */
    @Test
    void theJavaWindowOverTheWireKeepsWhatItsServed() {
        MockChatService svc = new MockChatService();
        try {
            var roles = CoreRoles.full(svc);
            for (String role : java.util.List.of(CoreRoles.MESSAGE_BOX, CoreRoles.PICKS)) {
                WireServer.Role r = app.unichat.Present.of(roles.get(role));
                Object java = r.implFor(app.unichat.service.JavaWindowOpener.ID);
                for (int i = 0; i <= 100; i++) r.implFor("tab-" + i); // more tabs than windows are kept
                org.junit.jupiter.api.Assertions.assertSame(java, r.implFor(app.unichat.service.JavaWindowOpener.ID), role + ": the same, never let go");
            }
        } finally {
            app.unichat.service.WindowViews.forget(svc);
            svc.stop();
        }
    }

    @Test
    void stickersGifsAndForwardsGoOnlyThroughTheRolesThatCheckThem() {
        com.fasterxml.jackson.databind.JsonNode roles = Contract.of(CoreRoles.full(new MockChatService())).path("roles");
        for (String gone : java.util.List.of("sendSticker", "sendGif", "forward")) assertFalse(roles.path("chat").has(gone), gone);
        assertFalse(roles.path("gifs").has("download"), "a file from any address");
        assertTrue(roles.path("picks").has("sendGif") && roles.path("picks").has("sendSticker") && roles.path("forwards").has("forward"));
        assertTrue(roles.path("chat").has("sendText"), "the rest of the chat stays");
    }

    @Test
    void secretGettersAreNeverServedToAPage() throws java.io.IOException, InterruptedException {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             java.net.http.HttpClient http = java.net.http.HttpClient.newBuilder().version(java.net.http.HttpClient.Version.HTTP_1_1).build()) {
            String spec = "{\"network\":\"INSTAGRAM\",\"required\":[\"sessionid\"],\"optional\":[],\"domains\":[\"instagram.com\"]}";
            for (String call : java.util.List.of(
                    "\"browserSignIn\",\"method\":\"findSessions\",\"types\":[\"app.unichat.api.CookieSpec\"],\"args\":[" + spec + "]",
                    "\"browserSignIn\",\"method\":\"fromCookieTxt\",\"types\":[\"java.nio.file.Path\",\"app.unichat.api.CookieSpec\"],\"args\":[\"x\"," + spec + "]",
                    "\"browserSignIn\",\"method\":\"fromCookieTxt\",\"types\":[\"java.nio.file.Path\",\"app.unichat.model.Network\"],\"args\":[\"x\",\"INSTAGRAM\"]",
                    "\"browserSignIn\",\"method\":\"chromeFor\",\"args\":[\"LINKEDIN\"]",
                    "\"browserSignIn\",\"method\":\"installedChrome\",\"args\":[]",
                    "\"telegramKeys\",\"method\":\"apiHash\",\"args\":[]")) {
                String body = "{\"role\":" + call + "}";
                String answer = http.send(java.net.http.HttpRequest.newBuilder(server.address().resolve("rpc"))
                        .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                        .POST(java.net.http.HttpRequest.BodyPublishers.ofString(body)).build(), java.net.http.HttpResponse.BodyHandlers.ofString()).body();
                // Both roles are the core's own now (api.CoreOnly), so not served at all; their methods stay in NeverServed
                // for the day a window is given one of them.
                assertTrue(answer.contains("\"ok\":false") && (answer.contains("No method") || answer.contains("No role")), call + " → " + answer);
            }
        }
        com.fasterxml.jackson.databind.JsonNode roles = Contract.of(CoreRoles.full(new MockChatService())).path("roles");
        for (String gone : java.util.List.of("findSessions", "fromCookieTxt", "chromeFor", "installedChrome")) {
            assertFalse(roles.path("browserSignIn").has(gone), gone);
        }
        assertFalse(roles.path("telegramKeys").has("apiHash"));
        assertTrue(roles.path("telegramKeys").isMissingNode(), "the core's own: a window signs in to Telegram through signIns");
    }

    @Test
    void theContractNeverListsWhatIsNeverServed() {
        com.fasterxml.jackson.databind.JsonNode roles = Contract.of(CoreRoles.window(new MockChatService(), null)).path("roles");
        com.fasterxml.jackson.databind.JsonNode prefs = roles.path("preferences");
        assertFalse(prefs.isMissingNode(), roles.fieldNames().toString());
        for (String gone : java.util.List.of("getString", "set", "clear", "dir", "cacheDir", "getBool", "setBool", "getInt", "getEnum", "getDouble")) {
            assertFalse(prefs.has(gone), gone);
        }
        assertTrue(prefs.has("language"));
        assertFalse(prefs.has("setSttCommand"), "a command the core runs: set only on this disk");
        assertFalse(roles.path("browserSignIn").has("chrome"));
    }

    /**
     * Every callback the window hands the core is let go someday: by a remove, by the next "on…", or when the future
     * its call answers ends. One that isn't (a job's "done") stays on both sides for good, and past the limit nothing
     * more registers. Read over every role and every role they hand out.
     */
    @Test
    void everyCallbackTheWindowHandsOverIsLetGoSomeday() {
        java.util.List<String> kept = new java.util.ArrayList<>();
        java.util.Deque<Class<?>> types = new java.util.ArrayDeque<>();
        Set<Class<?>> seen = new java.util.HashSet<>();
        CoreRoles.full(new MockChatService(), null).values().forEach(r -> types.add(r.type()));
        while (!types.isEmpty()) {
            Class<?> type = types.pop();
            if (!seen.add(type)) continue;
            for (var m : type.getMethods()) {
                if (java.lang.reflect.Modifier.isStatic(m.getModifiers())) continue;
                if (WireJson.staysThere(m.getReturnType())) types.add(m.getReturnType());
                boolean takesOne = java.util.Arrays.stream(m.getParameterTypes()).anyMatch(t -> WireJson.staysThere(t) && !WireMethods.answers(t)); // one that answers is only ever a role given back
                boolean letGo = m.getName().startsWith("add") || WireMethods.lets(m.getName()) || WireMethods.places(m)
                        || java.util.concurrent.CompletableFuture.class.isAssignableFrom(m.getReturnType());
                if (takesOne && !letGo) kept.add(type.getSimpleName() + "." + m.getName());
            }
        }
        assertEquals(java.util.List.of(), kept);
    }
}
