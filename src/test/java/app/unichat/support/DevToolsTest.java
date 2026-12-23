package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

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

    @Test
    void anAnswerFarTooBigEndsTheConnection() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean aborted = new java.util.concurrent.atomic.AtomicBoolean();
        java.net.http.WebSocket socket = new java.net.http.WebSocket() {
            @Override public java.util.concurrent.CompletableFuture<java.net.http.WebSocket> sendText(CharSequence data, boolean last) {
                return java.util.concurrent.CompletableFuture.completedFuture(this);
            }
            @Override public java.util.concurrent.CompletableFuture<java.net.http.WebSocket> sendBinary(java.nio.ByteBuffer data, boolean last) { return sendText("", last); }
            @Override public java.util.concurrent.CompletableFuture<java.net.http.WebSocket> sendPing(java.nio.ByteBuffer message) { return sendText("", true); }
            @Override public java.util.concurrent.CompletableFuture<java.net.http.WebSocket> sendPong(java.nio.ByteBuffer message) { return sendText("", true); }
            @Override public java.util.concurrent.CompletableFuture<java.net.http.WebSocket> sendClose(int statusCode, String reason) { return sendText("", true); }
            @Override public void request(long n) { /* nothing queued here */ }
            @Override public String getSubprotocol() { return ""; }
            @Override public boolean isOutputClosed() { return aborted.get(); }
            @Override public boolean isInputClosed() { return aborted.get(); }
            @Override public void abort() { aborted.set(true); }
        };
        DevTools tools = DevTools.over(socket); // NOPMD: CloseResource, over a fake socket; nothing to close
        String part = "x".repeat(1 << 20);
        for (int i = 0; i <= DevTools.MOST_CHARS / part.length() && !aborted.get(); i++) {
            var _ = tools.onText(socket, part, false);
        }
        assertTrue(aborted.get(), "a page can't fill the core's memory through Chrome");
    }
}
