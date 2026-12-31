package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A request's deadline ends with its headers: an answer that sent them and went quiet held its reader for good (the
 * cloud's round, the vault's lock). Whatever reads the body, it gives up; a body that arrives is whole.
 */
class StalledBodyTest {
    private static final byte[] BODY = "contenido".getBytes(StandardCharsets.UTF_8);
    private static final HttpClient CLIENT = HttpClient.newHttpClient();
    private final CountDownLatch never = new CountDownLatch(1);
    private final java.util.concurrent.ExecutorService handlers = java.util.concurrent.Executors.newCachedThreadPool();
    private HttpServer server;

    @BeforeEach
    void server() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/quiet", ex -> {
            ex.sendResponseHeaders(200, BODY.length);
            ex.getResponseBody().write(BODY[0]); // the headers only leave with a byte of the body
            ex.getResponseBody().flush();
            try {
                never.await(); // then not a byte more
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        server.createContext("/whole", ex -> {
            ex.sendResponseHeaders(200, BODY.length);
            try (var out = ex.getResponseBody()) {
                out.write(BODY);
            }
        });
        server.setExecutor(handlers); // each request its own: the quiet one holds its thread
        server.start();
    }

    @AfterEach
    void stop() {
        never.countDown();
        server.stop(0);
        handlers.shutdownNow();
    }

    private HttpRequest at(String path) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path)).build();
    }

    @Test
    void aBodyReadWholeGivesUpWhenItStops() {
        IOException bytes = assertThrows(IOException.class,
                () -> CLIENT.send(at("/quiet"), StalledBody.of(HttpResponse.BodyHandlers.ofByteArray(), Duration.ZERO)));
        assertTrue(StalledBody.stalled(bytes), bytes.toString());
        IOException text = assertThrows(IOException.class,
                () -> CLIENT.send(at("/quiet"), StalledBody.of(HttpResponse.BodyHandlers.ofString(), Duration.ZERO)));
        assertTrue(StalledBody.stalled(text), text.toString());
        assertFalse(Thread.currentThread().isInterrupted(), "nothing interrupts the reader");
    }

    @Test
    void aBodyReadAsAStreamGivesUpWhenItStops() throws Exception {
        HttpResponse<InputStream> r = CLIENT.send(at("/quiet"), StalledBody.of(HttpResponse.BodyHandlers.ofInputStream(), Duration.ZERO));
        try (InputStream in = r.body()) {
            IOException e = assertThrows(IOException.class, in::readAllBytes);
            assertTrue(StalledBody.stalled(e), e.toString());
        }
    }

    @Test
    void aBodyThatArrivesIsWhole() throws Exception {
        assertArrayEquals(BODY, CLIENT.send(at("/whole"), StalledBody.of(HttpResponse.BodyHandlers.ofByteArray(), StalledBody.QUIET)).body());
        try (InputStream in = CLIENT.send(at("/whole"), StalledBody.of(HttpResponse.BodyHandlers.ofInputStream(), StalledBody.QUIET)).body()) {
            assertArrayEquals(BODY, in.readAllBytes());
        }
        assertEquals(404, CLIENT.send(at("/none"), StalledBody.of(HttpResponse.BodyHandlers.discarding(), StalledBody.QUIET)).statusCode());
    }

    @Test
    void onlyAStallIsOne() {
        assertFalse(StalledBody.stalled(new IOException("refused")));
        assertFalse(StalledBody.stalled(null));
    }
}
