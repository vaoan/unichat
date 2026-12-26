package app.unichat.update;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The one question to GitHub, against a server of the test's own on this computer: what's sent, a refusal, a body too big. */
class GitHubLatestTest {
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<byte[]> body = new AtomicReference<>("{\"tag_name\":\"v1\"}".getBytes(StandardCharsets.UTF_8));
    private final Map<String, String> heard = new ConcurrentHashMap<>();
    private final HttpServer server = server();

    private HttpServer server() {
        try {
            HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
            s.createContext("/", ex -> {
                heard.put("User-Agent", String.valueOf(ex.getRequestHeaders().getFirst("User-Agent")));
                heard.put("Accept", String.valueOf(ex.getRequestHeaders().getFirst("Accept")));
                byte[] b = body.get();
                ex.sendResponseHeaders(status.get(), b.length);
                try (OutputStream out = ex.getResponseBody()) {
                    out.write(b);
                }
            });
            s.start();
            return s;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @AfterEach
    void stop() { server.stop(0); }

    private URI api() { return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/repos/mautrix/whatsapp/releases/latest"); }

    @Test
    void theAnswerIsReadAndOnlyUnichatsNameAndVersionAreSent() throws Exception {
        assertEquals("{\"tag_name\":\"v1\"}", GitHubLatest.fetch(api()));
        assertTrue(heard.getOrDefault("User-Agent", "").startsWith("Unichat/"), heard.toString());
        assertEquals("application/vnd.github+json", heard.get("Accept"));
    }

    @Test
    void anythingButTwoHundredIsAFailure() {
        status.set(403);
        IOException e = assertThrows(IOException.class, () -> GitHubLatest.fetch(api()));
        assertEquals("HTTP 403", e.getMessage());
    }

    @Test
    void aBodyOverTheCapIsAFailure() {
        body.set(new byte[(int) GitHubLatest.MAX_BYTES + 1]);
        assertThrows(IOException.class, () -> GitHubLatest.fetch(api()));
    }

    @Test
    void theAddressIsTheRepositorysLatestRelease() {
        assertEquals(URI.create("https://api.github.com/repos/mautrix/meta/releases/latest"), GitHubLatest.of("mautrix/meta"));
    }
}
