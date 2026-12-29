package app.unichat.wire;

import app.unichat.support.HttpClients;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * A window's link ends its own HTTP client when it closes (every call still waiting goes with it): with the shared
 * local one, closing it cut every call in flight on it (the bridges' sign-ins, the watchdog's probes, Chrome's sign-in
 * in the same program).
 */
class WireClientClosingTest {
    /** Nothing: the core only needs to be there. */
    @FunctionalInterface
    interface Nothing {
        String hello();
    }

    @Test
    void closingAWindowsLinkLeavesACallOnTheSharedLocalClientGoing() throws IOException, InterruptedException, ExecutionException {
        CountDownLatch answer = new CountDownLatch(1);
        CountDownLatch asked = new CountDownLatch(1);
        HttpServer slow = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        slow.createContext("/", ex -> {
            asked.countDown();
            try {
                answer.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            ex.sendResponseHeaders(204, -1);
            ex.close();
        });
        slow.start();
        try (WireServer core = WireServer.start(Map.of("nothing", new WireServer.Role(Nothing.class, (Nothing) () -> "hi")))) {
            CompletableFuture<HttpResponse<Void>> inFlight = HttpClients.Kind.LOCAL.client().sendAsync(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + slow.getAddress().getPort() + "/")).build(),
                    HttpResponse.BodyHandlers.discarding());
            asked.await();
            WireClient.connect(core.address(), core.token()).close();
            answer.countDown();
            assertEquals(204, inFlight.get().statusCode(), "the call on the shared client went on");
        } finally {
            answer.countDown();
            slow.stop(0);
        }
    }

    /**
     * News still arriving as a window's link closes is told to nobody: handed to the thread it had let go, the refusal
     * ended the events' reader with an error ("wire-events-reader: RejectedExecutionException", CI's log).
     */
    @Test
    void newsArrivingAsItClosesIsToldToNobody() throws IOException {
        try (WireServer core = WireServer.start(Map.of("nothing", new WireServer.Role(Nothing.class, (Nothing) () -> "hi")))) {
            WireClient link = WireClient.connect(core.address(), core.token()); // NOPMD: CloseResource, closed on the next line: what it hears after is the test
            link.close();
            CountDownLatch ready = new CountDownLatch(1);
            org.junit.jupiter.api.Assertions.assertDoesNotThrow(() -> link.heardLine("data: {\"role\":\"nothing\"}", ready));
        }
    }
}
