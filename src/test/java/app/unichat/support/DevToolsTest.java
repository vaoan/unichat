package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;

/** A debugging socket that never opens says so as its own failure (the sign-in tells the person in their words). */
class DevToolsTest {
    @Test
    void aSocketThatNeverOpensIsUnreachable() throws Exception {
        HttpServer plain = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        plain.createContext("/", x -> {
            x.sendResponseHeaders(404, -1);
            x.close();
        });
        plain.start();
        try (HttpClient http = HttpClient.newHttpClient()) {
            assertThrows(DevTools.Unreachable.class, () -> DevTools.connect(http, "ws://127.0.0.1:" + plain.getAddress().getPort() + "/devtools"));
        } finally {
            plain.stop(0);
        }
    }
}
