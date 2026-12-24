package app.unichat.cloud;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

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
}
