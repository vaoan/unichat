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

    /**
     * A download that's over is out of those under way before it's told: asked again as soon as it failed (502), it's
     * asked of the server again, never handed back (CI, 2026-12-31: the finished one was still there a moment).
     */
    @Test
    void askedAgainTheMomentItFailedItIsAskedOfTheServerAgain() throws Exception {
        status = 502;
        errcode = "M_UNKNOWN";
        try (ExecutorService io = Executors.newSingleThreadExecutor()) {
            MediaDownloader media = media(io);
            assertThrows(ExecutionException.class, () -> media.media(avatar(), 0, 0).get());
            int once = requests.getAndSet(0); // what one download asks
            String url = avatar();
            java.util.concurrent.CountDownLatch go = new java.util.concurrent.CountDownLatch(1);
            io.execute(() -> {
                try {
                    go.await(); // the download waits behind this, so what follows is attached before it ends
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
            java.util.concurrent.CompletableFuture<java.nio.file.Path> first = media.media(url, 0, 0);
            java.util.concurrent.CompletableFuture<java.util.concurrent.CompletableFuture<java.nio.file.Path>> then = new java.util.concurrent.CompletableFuture<>();
            var _ = first.whenComplete((p, e) -> then.complete(media.media(url, 0, 0))); // on the io thread, the moment it fails
            go.countDown();
            assertThrows(ExecutionException.class, first::get);
            java.util.concurrent.CompletableFuture<java.nio.file.Path> again = then.get();
            org.junit.jupiter.api.Assertions.assertNotSame(first, again, "a new download, not the one that just failed");
            assertThrows(ExecutionException.class, again::get);
            assertEquals(2 * once, requests.get());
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
