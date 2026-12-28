package app.unichat.support;

import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * A server on this computer that sends every request elsewhere ({@link #to}) or answers it itself, and keeps what reached
 * it: the method, the path, the headers a credential travels in and the body. Two of them, on two ports, are two origins;
 * a redirect to its own address answers there.
 */
public final class RedirectingServer implements AutoCloseable {
    /** One request as it arrived. */
    public record Arrived(String method, String path, String authorization, String cookie, String body) {}

    private final HttpServer server;
    private final List<Arrived> arrived = new CopyOnWriteArrayList<>();
    private volatile int status = 200;
    private volatile int answerStatus = 200;
    private volatile String location = "";
    private volatile String answer = "{}";

    public RedirectingServer() {
        try {
            server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        server.createContext("/", ex -> {
            try (ex) {
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                arrived.add(new Arrived(ex.getRequestMethod(), ex.getRequestURI().getRawPath(),
                        String.valueOf(ex.getRequestHeaders().getFirst("Authorization")),
                        String.valueOf(ex.getRequestHeaders().getFirst("Cookie")), body));
                // The place it sends to, when that is here, answers: a redirect to itself would never end.
                boolean sends = !location.isEmpty() && !location.equals(uri(ex.getRequestURI().getRawPath()).toString());
                if (sends) ex.getResponseHeaders().add("Location", location);
                byte[] out = sends ? new byte[0] : answer.getBytes(StandardCharsets.UTF_8);
                ex.getResponseHeaders().add("Content-Type", "application/json");
                ex.sendResponseHeaders(sends ? status : answerStatus, out.length == 0 ? -1 : out.length);
                if (out.length > 0) ex.getResponseBody().write(out);
            }
        });
        server.start();
    }

    /** Every request from now on answered {@code code} with {@code where} as its Location. */
    public RedirectingServer to(int code, String where) {
        status = code;
        location = where;
        return this;
    }

    /** Every request from now on answered {@code code} with {@code json}. */
    public RedirectingServer answers(int code, String json) {
        answerStatus = code;
        location = "";
        answer = json;
        return this;
    }

    /** This server's address, with {@code path}. */
    public URI uri(String path) {
        return URI.create("http://127.0.0.1:" + server.getAddress().getPort() + path);
    }

    /** What reached this server, in order. */
    public List<Arrived> arrived() {
        return List.copyOf(arrived);
    }

    @Override
    public void close() {
        server.stop(0);
    }
}
