package app.unichat.login;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A call to a bridge on this computer (plain http) never offers HTTP/2, as nothing sent to the local server does. */
class ProvisioningPlainHttpTest {
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @Test
    void aCallToABridgeNeverOffersHttp2() throws Exception {
        List<String> offered = new CopyOnWriteArrayList<>();
        HttpServer bridge = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        bridge.createContext("/", x -> {
            String upgrade = x.getRequestHeaders().getFirst("Upgrade");
            offered.add(upgrade == null ? "" : upgrade);
            x.getRequestBody().readAllBytes();
            byte[] answer = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, answer.length);
            x.getResponseBody().write(answer);
            x.close();
        });
        bridge.start();
        try {
            String url = "http://127.0.0.1:" + bridge.getAddress().getPort() + "/_matrix/provision/v3/login/start/x";
            Provisioning.Answer a = Provisioning.call(HTTP, "POST", url, "token", new ObjectMapper().createObjectNode(), Duration.ofDays(1));
            assertEquals(200, a.status());
            assertEquals(List.of(""), offered, "no Upgrade header on the request");
        } finally {
            bridge.stop(0);
        }
    }
}
