package app.unichat.cloud;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.BindException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The browser's way back: a sign-in cancelled frees the port at once, whatever the answer is still working out. */
class LoopbackTest {
    @Test
    void stoppingNeverWaitsForAnAnswerBeingWorkedOut() throws Exception {
        HttpServer s = Loopback.server(0);
        CountDownLatch working = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        s.createContext("/back", ex -> {
            working.countDown();
            try {
                release.await(); // a token exchange with a slow service
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        s.start();
        HttpClient http = HttpClient.newHttpClient(); // NOPMD: CloseResource, shutdownNow in finally: close() waits for the held call
        try {
            var _ = http.sendAsync(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + s.getAddress().getPort() + "/back")).build(),
                    HttpResponse.BodyHandlers.discarding());
            working.await();
            Thread stopping = Thread.ofPlatform().start(() -> s.stop(0));
            stopping.join(); // lesson-ok: test-future-join (a Thread, which JUnit's timeout can interrupt)
            assertEquals(1, release.getCount(), "stopped while the answer was still being worked out");
        } finally {
            release.countDown();
            http.shutdownNow();
        }
    }

    /**
     * Whoever hears a sign-in end finds its port already free, however it ended: the port was freed after the end was
     * told, so a caller (CI's DropboxTest) that bound it again at once found it busy now and then.
     */
    @Test
    void whoeverHearsTheEndFindsThePortFree() throws Exception {
        List<Consumer<CompletableFuture<String>>> endings = List.of(f -> f.complete("ok"),
                f -> f.completeExceptionally(new IOException("no")), f -> f.cancel(false));
        for (Consumer<CompletableFuture<String>> end : endings) {
            HttpServer s = Loopback.server(0);
            s.start();
            int port = s.getAddress().getPort();
            Loopback.Outcome<String> result = new Loopback.Outcome<>();
            Loopback.until(s, result, PCloudTest.NO_LIMIT);
            // Heard after until's own listener was added, as a caller's get() or whenComplete is: told first.
            CompletableFuture<Boolean> free = result.handle((_, _) -> free(port));
            end.accept(result);
            assertTrue(free.get(), "the port was free when the end was heard");
        }
    }

    private static boolean free(int port) {
        try {
            Loopback.server(port).stop(0);
            return true;
        } catch (BindException busy) {
            return false;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
