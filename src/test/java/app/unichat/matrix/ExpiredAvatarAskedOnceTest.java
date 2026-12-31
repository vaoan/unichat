package app.unichat.matrix;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * WhatsApp's bridge was asked for the same four expired avatars 50-172 times each (2026-12), every few hours of one run,
 * answering 404 "Avatar is no longer available" each time: an address answered "not there" is asked once, the initials
 * drawn meanwhile, and what may come next time (the bridge asking the phone, a 502) is asked again.
 */
class ExpiredAvatarAskedOnceTest {
    private HttpServer server;
    private final AtomicInteger requests = new AtomicInteger();
    private volatile int status = 404;
    private volatile String errcode = "M_NOT_FOUND";

    @BeforeEach
    void server() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            requests.incrementAndGet();
            byte[] body = ("{\"errcode\":\"" + errcode + "\",\"error\":\"Avatar is no longer available\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(status, body.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(body);
            }
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private MediaDownloader media(ExecutorService io) {
        return new MediaDownloader(new MatrixClient("http://127.0.0.1:" + server.getAddress().getPort(), "t"), io);
    }

    private static String avatar() {
        return "mxc://example.org/avatar" + System.nanoTime();
    }

    @Test
    void anAvatarAnswered404IsAskedOnceNotOnEveryRedraw() throws Exception {
        try (ExecutorService io = Executors.newSingleThreadExecutor()) {
            MediaDownloader media = media(io);
            String url = avatar();
            ExecutionException first = assertThrows(ExecutionException.class, () -> media.media(url, 96, 96).get());
            assertTrue(MediaDownloader.gone(first), first.toString());
            int asked = requests.get();
            assertTrue(asked > 0);
            for (int redraw = 0; redraw < 5; redraw++) {
                ExecutionException again = assertThrows(ExecutionException.class, () -> media.media(url, 96, 96).get());
                assertTrue(MediaDownloader.gone(again), "still gone: the initials stay");
                assertThrows(ExecutionException.class, () -> media.media(url, 0, 0).get());
            }
            assertEquals(asked, requests.get(), "no redraw or sync asked the server again");
        }
    }

    @Test
    void whatTheBridgeMayStillFetchIsAskedAgain() throws Exception {
        for (String[] answer : new String[][] {{"404", GoneMedia.RELOAD_NEEDED}, {"502", "M_UNKNOWN"}}) {
            status = Integer.parseInt(answer[0]);
            errcode = answer[1];
            requests.set(0);
            try (ExecutorService io = Executors.newSingleThreadExecutor()) {
                MediaDownloader media = media(io);
                String url = avatar();
                assertThrows(ExecutionException.class, () -> media.media(url, 0, 0).get());
                int once = requests.get();
                assertThrows(ExecutionException.class, () -> media.media(url, 0, 0).get());
                assertEquals(2 * once, requests.get(), answer[0] + " " + answer[1] + " may work next time");
            }
        }
    }
}
