package app.unichat.matrix;

import app.unichat.support.RedirectingServer;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A homeserver's redirect to another host: the JDK's own following sent a message, or the password of a sign-in, to
 * that host as it was (only the token was dropped). What carries a body stays on the homeserver's origin; a plain GET
 * (media kept elsewhere) may go, without the token ({@code support/SameOriginRedirects}).
 */
class MatrixRedirectTest {
    @Test
    void aMessageRedirectedToAnotherHostIsNeverSentThere() throws Exception {
        try (RedirectingServer home = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            home.to(307, other.uri("/stolen").toString());
            MatrixClient client = new MatrixClient(home.uri("").toString(), "tok");
            assertEquals(307, assertThrows(MatrixException.class, () -> client.sendEvent("!room:x", "m.room.message", "t1", Map.of("body", "private"))).status());
            assertEquals(List.of(), other.arrived());
        }
    }

    @Test
    void aSignInsPasswordRedirectedToAnotherHostIsNeverSentThere() throws Exception {
        try (RedirectingServer home = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            home.to(308, other.uri("/stolen").toString());
            MatrixClient anon = new MatrixClient(app.unichat.support.HttpClients.Kind.MATRIX.client(), home.uri("").toString(), null);
            assertEquals(308, assertThrows(MatrixException.class, () -> anon.post(MatrixClient.CLIENT + "/login", Map.of("password", "hunter2"))).status());
            assertEquals(List.of(), other.arrived());
        }
    }

    @Test
    void aGetRedirectedToAnotherHostGoesWithoutTheToken() throws Exception {
        try (RedirectingServer home = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            home.to(302, other.uri("/elsewhere").toString());
            other.answers(200, "{\"versions\":[\"v1.11\"]}");
            MatrixClient client = new MatrixClient(home.uri("").toString(), "tok");
            assertEquals("v1.11", client.get("/_matrix/client/versions").path("versions").get(0).asText());
            assertEquals("null", other.arrived().getFirst().authorization());
        }
    }

    @Test
    void aRedirectWithinTheHomeserverKeepsTheMessageAndTheToken() throws Exception {
        try (RedirectingServer home = new RedirectingServer()) {
            home.answers(200, "{\"event_id\":\"$e\"}");
            home.to(307, home.uri("/moved").toString());
            MatrixClient client = new MatrixClient(home.uri("").toString(), "tok");
            assertEquals("$e", client.sendEvent("!room:x", "m.room.message", "t1", Map.of("body", "hi")).path("event_id").asText());
            RedirectingServer.Arrived landed = home.arrived().get(1);
            assertEquals("PUT", landed.method());
            assertEquals("Bearer tok", landed.authorization());
            assertEquals("{\"body\":\"hi\"}", landed.body());
        }
    }
}
