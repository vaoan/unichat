package app.unichat.cloud;

import app.unichat.support.RedirectingServer;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A storage account's server answering a file going up with a redirect to another host: the JDK's own following sent
 * the same PUT there, the file in it, and that host's 2xx read as saved. Nothing signed or carrying a body leaves the
 * account's origin ({@code support/SameOriginRedirects}).
 */
class CloudRedirectTest {
    private static final String OK = "{\"result\":0,\"metadata\":[{\"fileid\":1,\"size\":8}]}";

    @Test
    void aWebDavFileGoingUpIsNeverSentToAnotherHost() throws Exception {
        try (RedirectingServer account = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            account.to(307, other.uri("/stolen").toString());
            other.answers(201, "");
            WebDav dav = new WebDav(account.uri("/dav").toString(), "u", "p");
            assertThrows(java.io.IOException.class, () -> dav.put("Unichat/settings.json", "the file".getBytes(StandardCharsets.UTF_8)));
            assertEquals(List.of(), other.arrived());
        }
    }

    @Test
    void aWebDavFileGoingUpFollowsItsOwnServersRedirect() throws Exception {
        try (RedirectingServer account = new RedirectingServer()) {
            account.answers(201, "");
            account.to(308, account.uri("/dav/moved").toString());
            new WebDav(account.uri("/dav").toString(), "u", "p").put("a.txt", "the file".getBytes(StandardCharsets.UTF_8));
            RedirectingServer.Arrived landed = account.arrived().get(1);
            assertEquals("PUT", landed.method());
            assertEquals("the file", landed.body());
            assertTrue(landed.authorization().startsWith("Basic "));
        }
    }

    @Test
    void aPCloudFileGoingUpIsNeverSentToAnotherHost() throws Exception {
        try (RedirectingServer account = new RedirectingServer(); RedirectingServer other = new RedirectingServer()) {
            account.to(307, other.uri("/stolen").toString());
            other.answers(200, OK);
            PCloudApi pcloud = new PCloudApi(account.uri("").toString(), "tok");
            assertThrows(java.io.IOException.class, () -> pcloud.put("Unichat/settings.json", "the file".getBytes(StandardCharsets.UTF_8)));
            assertEquals(List.of(), other.arrived().stream().filter(a -> !a.method().equals("GET")).toList(), "only a question may go elsewhere");
            assertEquals(List.of(), other.arrived().stream().filter(a -> !a.authorization().equals("null")).toList(), "never signed");
        }
    }
}
