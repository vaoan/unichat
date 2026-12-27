package app.unichat.matrix;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Nothing sent to a homeserver over plain http (the local one) offers HTTP/2: tuwunel on Windows never read the body of
 * a request carrying "Upgrade: h2c", so every POST and PUT (a login, a message, a file) waited 75 s and failed.
 */
class MatrixClientPlainHttpTest {
    @TempDir
    Path dir;

    @Test
    void aRequestAnUploadAndADownloadNeverOfferHttp2() throws Exception {
        List<String> offered = new CopyOnWriteArrayList<>();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", x -> {
            String upgrade = x.getRequestHeaders().getFirst("Upgrade");
            offered.add(x.getRequestMethod() + " " + (upgrade == null ? "" : upgrade));
            x.getRequestBody().readAllBytes();
            byte[] answer = "{\"content_uri\":\"mxc://localhost/a\"}".getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(200, answer.length);
            x.getResponseBody().write(answer);
            x.close();
        });
        server.start();
        try (var http = app.unichat.support.HttpClients.Kind.MATRIX.fresh()) {
            MatrixClient client = new MatrixClient(http, "http://127.0.0.1:" + server.getAddress().getPort(), "token");
            client.post(MatrixClient.CLIENT + "/login", MatrixClient.JSON.createObjectNode());
            client.sendEvent("!room:localhost", "m.room.message", "txn", MatrixClient.JSON.createObjectNode());
            Path file = Files.writeString(dir.resolve("f.txt"), "hello");
            client.upload(file, "text/plain", "f.txt");
            client.download("/_matrix/client/v1/media/download/localhost/a", true, dir.resolve("got"));
            assertEquals(List.of("POST ", "PUT ", "POST ", "GET "), offered, "no Upgrade header on any of them");
        } finally {
            server.stop(0);
        }
    }
}
