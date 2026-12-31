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
        for (HttpResponse.BodyHandler<?> handler : java.util.List.of(HttpResponse.BodyHandlers.ofByteArray(), HttpResponse.BodyHandlers.ofString())) {
            StalledBody.Watch watch = StalledBody.watch(Duration.ZERO);
            assertThrows(IOException.class, () -> CLIENT.send(at("/quiet"), watch.of(handler)));
            assertTrue(watch.stalled(), "the stall is what failed it");
        }
        assertFalse(Thread.currentThread().isInterrupted(), "nothing interrupts the reader");
    }

    /** Read as it comes, the stall is in what the read throws; or it came first and failed the answer itself. */
    @Test
    void aBodyReadAsAStreamGivesUpWhenItStops() {
        StalledBody.Watch watch = StalledBody.watch(Duration.ZERO);
        IOException e = assertThrows(IOException.class, () -> {
            try (InputStream in = CLIENT.send(at("/quiet"), watch.of(HttpResponse.BodyHandlers.ofInputStream())).body()) {
                in.readAllBytes();
            }
        });
        assertTrue(watch.stalled(), e.toString());
    }

    @Test
    void aBodyThatArrivesIsWhole() throws Exception {
        StalledBody.Watch watch = StalledBody.watch(StalledBody.QUIET);
        assertArrayEquals(BODY, CLIENT.send(at("/whole"), watch.of(HttpResponse.BodyHandlers.ofByteArray())).body());
        try (InputStream in = CLIENT.send(at("/whole"), watch.of(HttpResponse.BodyHandlers.ofInputStream())).body()) {
            assertArrayEquals(BODY, in.readAllBytes());
        }
        assertEquals(404, CLIENT.send(at("/none"), watch.of(HttpResponse.BodyHandlers.discarding())).statusCode());
        assertFalse(watch.stalled());
    }

    @Test
    void onlyAStallIsOne() {
        assertTrue(StalledBody.stalled(new IOException(new StalledBody.Stalled(Duration.ZERO))), "a read that says it");
        assertFalse(StalledBody.stalled(new IOException("refused")));
        assertFalse(StalledBody.stalled(null));
    }
}
