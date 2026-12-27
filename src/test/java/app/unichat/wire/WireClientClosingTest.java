package app.unichat.wire;

import app.unichat.support.HttpClients;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A window's link ends its own HTTP client when it closes (every call still waiting goes with it): with the shared
 * local one, closing it would have ended the bridges' sign-ins, the watchdog's probes and Chrome's sign-in in the same
 * program, each failing "closed" from then on.
 */
class WireClientClosingTest {
    /** Nothing: the server only needs to be there. */
    public interface Nothing {
        String hello();
    }

    @Test
    void closingAWindowsLinkLeavesTheSharedLocalClientWorking() throws IOException, InterruptedException {
        try (WireServer server = WireServer.start(Map.of("nothing", new WireServer.Role(Nothing.class, (Nothing) () -> "hi")))) {
            WireClient.connect(server.address(), server.token()).close();
            HttpResponse<Void> r = HttpClients.Kind.LOCAL.client().send(HttpRequest.newBuilder(server.address()).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertTrue(r.statusCode() > 0, "answered: " + r.statusCode());
        }
    }
}
