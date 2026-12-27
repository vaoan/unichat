package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpRequest;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** A stranger's address asked hop by hop: every redirect checked as the first, and only so many of them. */
class CheckedFetchTest {
    private static final Set<String> HTTP = Set.of("http");

    /** A server on this machine: {@code /to-v6} sends to its own port over IPv6, {@code /loop} to itself. */
    private static HttpServer server(List<String> asked) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", ex -> {
            String path = ex.getRequestURI().getPath();
            asked.add(path);
            String to = switch (path) {
                case "/to-v6" -> "http://[::1]:" + s.getAddress().getPort() + "/inside";
                case "/to-file" -> "file:///etc/hosts";
                case "/loop" -> "/loop";
                default -> null;
            };
            if (to != null) ex.getResponseHeaders().add("Location", to);
            ex.sendResponseHeaders(to != null ? 302 : 200, -1);
            ex.close();
        });
        s.start();
        return s;
    }

    private static CheckedFetch.Answer open(HttpServer s, String path) throws IOException, InterruptedException {
        URI first = URI.create("http://127.0.0.1:" + s.getAddress().getPort() + path);
        // Only IPv4 is "public" here: the first hop goes, a redirect elsewhere is refused before it's asked.
        return CheckedFetch.open(first, HTTP, a -> a instanceof Inet4Address, uri -> HttpRequest.newBuilder(uri).build());
    }

    @Test
    void aRedirectToWhereTheFirstCouldntGoIsRefusedBeforeItsAsked() throws Exception {
        List<String> asked = new CopyOnWriteArrayList<>();
        HttpServer s = server(asked);
        try {
            IOException refused = assertThrows(IOException.class, () -> open(s, "/to-v6"));
            assertEquals(I18n.t("link.addressNotAllowed"), refused.getMessage());
            IOException scheme = assertThrows(IOException.class, () -> open(s, "/to-file"));
            assertEquals(I18n.t("link.notAllowed"), scheme.getMessage());
            assertEquals(List.of("/to-v6", "/to-file"), asked, "the second hops never asked");
        } finally {
            s.stop(0);
        }
    }

    @Test
    void onlySoManyRedirectsAreFollowed() throws Exception {
        List<String> asked = new CopyOnWriteArrayList<>();
        HttpServer s = server(asked);
        try {
            IOException tooMany = assertThrows(IOException.class, () -> open(s, "/loop"));
            assertEquals(I18n.t("link.tooManyRedirects"), tooMany.getMessage());
            assertEquals(CheckedFetch.MAX_REDIRECTS + 1, asked.size());
            CheckedFetch.Answer fine = open(s, "/fine");
            fine.response().body().close();
            assertEquals(200, fine.response().statusCode(), "an answer that isn't a redirect is the answer");
        } finally {
            s.stop(0);
        }
    }
}
