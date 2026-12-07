package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Over plain http a request asks for HTTP/1.1 and never offers HTTP/2: tuwunel on Windows left a POST carrying
 * "Upgrade: h2c" waiting 75 s for a body it never read, so the local account was never created.
 */
class RequestsTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Test
    void aPlainHttpRequestNeverOffersHttp2() throws Exception {
        List<String> offered = new CopyOnWriteArrayList<>();
        HttpServer server = recording(offered);
        try {
            URI uri = URI.create("http://127.0.0.1:" + server.getAddress().getPort() + "/x");
            HttpResponse<Void> r = HTTP.send(Requests.to(uri).POST(HttpRequest.BodyPublishers.ofString("{}")).build(),
                    HttpResponse.BodyHandlers.discarding());
            assertEquals(200, r.statusCode());
            assertEquals(List.of(""), offered, "no Upgrade header on the request");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void anHttpsRequestLeavesTheVersionToTheClient() {
        assertTrue(Requests.to(URI.create("https://example.org/x")).build().version().isEmpty(),
                "agreed while connecting (ALPN), HTTP/2 where the server has it");
        assertEquals(HttpClient.Version.HTTP_1_1, Requests.to(URI.create("HTTP://127.0.0.1:1/x")).build().version().orElseThrow());
    }

    /** A server that notes each request's Upgrade header ("" for none) and answers 200. */
    private static HttpServer recording(List<String> offered) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        s.createContext("/", x -> {
            String upgrade = x.getRequestHeaders().getFirst("Upgrade");
            offered.add(upgrade == null ? "" : upgrade);
            x.getRequestBody().readAllBytes();
            x.sendResponseHeaders(200, -1);
            x.close();
        });
        s.start();
        return s;
    }
}
