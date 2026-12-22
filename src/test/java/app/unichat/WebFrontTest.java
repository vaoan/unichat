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
            assertTrue(session.body().contains(s.token()), "the page trades its code for the token");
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
