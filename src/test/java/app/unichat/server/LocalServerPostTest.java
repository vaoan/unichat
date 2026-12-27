package app.unichat.server;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The local account's registration has a time limit of its own: the shared local client has no connect timeout, and
 * before it only that bounded the call, so a homeserver that took the request and never answered held the start.
 */
class LocalServerPostTest {
    @Test
    void aServerThatNeverAnswersEndsInATimeout() throws IOException {
        CountDownLatch end = new CountDownLatch(1);
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            try {
                end.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.close();
        });
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        try {
            URI url = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/_matrix/client/v3/register");
            assertThrows(HttpTimeoutException.class,
                    () -> LocalServer.postJson(url, new ObjectMapper().createObjectNode(), Duration.ofMillis(200)));
        } finally {
            end.countDown();
            server.stop(0);
        }
    }

    @Test
    void theRegistrationIsGivenAMinute() {
        assertTrue(LocalServer.ANSWER.compareTo(Duration.ofMinutes(2)) <= 0 && !LocalServer.ANSWER.isZero(), LocalServer.ANSWER.toString());
    }
}
