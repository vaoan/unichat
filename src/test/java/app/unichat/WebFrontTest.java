package app.unichat;

import app.unichat.service.MockChatService;
import app.unichat.wire.WireServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** "--web-front": the same core served to a page in the browser, opened with its token where only the page reads it. */
class WebFrontTest {
    @AfterEach
    void off() {
        System.clearProperty(WebFront.FLAG);
    }

    @Test
    void onlyWhenAskedFor() {
        WebFront.fromArguments(new String[] {"--other"});
        assertNull(WebFront.openIfAsked(app.unichat.wire.CoreRoles.window(new MockChatService(), null), u -> { throw new AssertionError("nothing opened"); }));
    }

    /**
     * A tab that lost its code (a browser restarted, a tab duplicated, the address typed) gets in again by opening
     * Unichat again: the core already running opens a new page, with a new code, each time it is asked.
     */
    @Test
    void openingUnichatAgainOpensANewPageWithANewCode(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.util.concurrent.BlockingQueue<String> opened = new java.util.concurrent.LinkedBlockingQueue<>();
        try (OneInstance first = Present.of(OneInstance.claim(dir));
             WireServer s = WireServer.start(app.unichat.wire.CoreRoles.window(new MockChatService(), null))) {
            WebFront.openEachTimeAsked(first, s, opened::add);
            assertNull(OneInstance.claim(dir), "a second Unichat on the folder");
            String one = opened.take();
            assertNull(OneInstance.claim(dir), "and a third");
            String two = opened.take();
            assertTrue(one.startsWith(s.address() + "#") && two.startsWith(s.address() + "#"), one + " " + two);
            assertNotEquals(one, two, "a code each time");
        }
    }

    /** A tab gone (closed, its program killed) is told to the core's places, in one program as with the core alone. */
    @Test
    void aTabGoneIsToldToThePlaces() throws Exception {
        java.util.concurrent.CompletableFuture<String> gone = new java.util.concurrent.CompletableFuture<>();
        java.util.function.Consumer<String> told = gone::complete;
        app.unichat.service.WindowStates.shared().addGoneListener(told);
        HttpClient http = HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for open streams
        try (WireServer s = WireServer.start(app.unichat.wire.CoreRoles.window(new MockChatService(), null), 0,
                new WireServer.Limits(1 << 20, 1000, java.time.Duration.ofMinutes(1), 10, java.time.Duration.ofMillis(20)))) {
            WebFront.serve(s);
            var events = http.send(HttpRequest.newBuilder(URI.create(s.address() + "events?window=tab-9&token="
                    + s.token() + "&contract=" + app.unichat.wire.Contract.CURRENT)).build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            var _ = events.body().readNBytes(": ready\n\n".length()); // open
            events.body().close(); // the tab closed
            assertEquals("tab-9", gone.get());
        } finally {
            http.shutdownNow();
            app.unichat.service.WindowStates.shared().removeGoneListener(told);
        }
    }

    @Test
    void askedForThePageOpensWithItsTokenInTheFragment() throws Exception {
        WebFront.fromArguments(new String[] {"--web-front"});
        List<String> opened = new ArrayList<>();
        WireServer s = Present.of(WebFront.openIfAsked(app.unichat.wire.CoreRoles.window(new MockChatService(), null), opened::add));
        try (s; HttpClient http = HttpClient.newHttpClient()) {
            assertEquals(1, opened.size());
            String code = opened.getFirst().substring(opened.getFirst().indexOf('#') + 1);
            assertTrue(opened.getFirst().startsWith(s.address() + "#"), "a code after #: the browser never sends it");
            assertFalse(code.contains(s.token()), "never the token in an address");
            HttpResponse<String> session = http.send(HttpRequest.newBuilder(URI.create(s.address() + "session"))
                    .header("Origin", s.address().toString().replaceAll("/$", ""))
                    .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"" + code + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
            assertTrue(session.body().contains("\"token\""), "the page trades its code for a session: " + session.body());
            assertFalse(session.body().contains(s.token()), "its own, never the owner's");
            HttpResponse<String> page = http.send(HttpRequest.newBuilder(s.address()).build(), HttpResponse.BodyHandlers.ofString());
            assertEquals(200, page.statusCode());
            assertTrue(page.body().contains("ui.js"));
            String policy = page.headers().firstValue("Content-Security-Policy").orElse("");
            assertTrue(policy.contains("default-src 'self'") && policy.contains("frame-ancestors 'none'"), policy);
            assertEquals("no-referrer", page.headers().firstValue("Referrer-Policy").orElse(""));
            HttpResponse<String> outside = http.send(HttpRequest.newBuilder(URI.create(s.address() + "..%2Fsettings.properties")).build(),
                    HttpResponse.BodyHandlers.ofString());
            assertEquals(404, outside.statusCode(), "only the page's own files");
        }
    }
}
