package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A debugging socket that never opens says so as its own failure (the sign-in tells the person in their words). */
class DevToolsTest {
    /**
     * A WebSocket server on loopback that answers each handshake only once {@code answer} lets it: a Chrome slow to
     * open its socket, as on a loaded machine.
     */
    private static java.net.ServerSocket heldHandshake(java.util.concurrent.CountDownLatch answer) throws java.io.IOException {
        java.net.ServerSocket server = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().name("held-handshake").start(() -> {
            try (java.net.Socket s = server.accept()) {
                var in = new java.io.BufferedReader(new java.io.InputStreamReader(s.getInputStream(), java.nio.charset.StandardCharsets.US_ASCII));
                String key = "";
                for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                    if (line.toLowerCase(java.util.Locale.ROOT).startsWith("sec-websocket-key:")) key = line.substring(line.indexOf(':') + 1).trim();
                }
                answer.await();
                String accept = java.util.Base64.getEncoder().encodeToString(java.security.MessageDigest.getInstance("SHA-1")
                        .digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
                s.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                        + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n").getBytes(java.nio.charset.StandardCharsets.US_ASCII));
                s.getOutputStream().flush();
                var _ = s.getInputStream().read(); // held open until the client goes
            } catch (java.io.IOException | InterruptedException | java.security.NoSuchAlgorithmException ended) {
                // the test is over
            }
        });
        return server;
    }

    /** Whether {@code t} is parked in an untimed wait for a future (not one with a deadline of its own). */
    private static boolean waitingWithNoLimit(Thread t) {
        return t.getState() == Thread.State.WAITING && java.util.Arrays.stream(t.getStackTrace())
                .anyMatch(f -> "waitingGet".equals(f.getMethodName()) && f.getClassName().endsWith("CompletableFuture"));
    }

    /**
     * {@code WebBarsUiTest} failed under load with "The browser's debugging socket didn't open": every connection had
     * 5 seconds, a guess, and the tests' own Chrome took longer. The tests connect with no limit of their own.
     */
    @Test
    void aSocketSlowToOpenIsWaitedForWithNoLimit() throws Exception {
        java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
        try (java.net.ServerSocket server = heldHandshake(answer); HttpClient http = HttpClient.newHttpClient()) {
            java.util.concurrent.CompletableFuture<DevTools> opened = new java.util.concurrent.CompletableFuture<>();
            Thread connecting = Thread.ofPlatform().name("connecting").start(() -> {
                try {
                    opened.complete(DevTools.connect(http, "ws://127.0.0.1:" + server.getLocalPort() + "/devtools"));
                } catch (java.io.IOException | InterruptedException | RuntimeException e) {
                    opened.completeExceptionally(e);
                }
            });
            try {
                while (connecting.isAlive() && !waitingWithNoLimit(connecting)) Thread.onSpinWait();
                assertTrue(waitingWithNoLimit(connecting), "it waits for the socket with no deadline of its own: " + opened);
            } finally {
                answer.countDown(); // before the client closes: close() waits for a handshake still held
            }
            try (DevTools tools = opened.get()) {
                assertNotNull(tools, "open once it answers");
            }
        }
    }

    @Test
    void aSocketNotOpenWithinItsPatienceIsUnreachable() throws Exception {
        java.util.concurrent.CountDownLatch answer = new java.util.concurrent.CountDownLatch(1);
        HttpClient http = HttpClient.newHttpClient(); // NOPMD: CloseResource, ended with shutdownNow: close() would wait for the handshake held
        try (java.net.ServerSocket server = heldHandshake(answer)) {
            assertThrows(DevTools.Unreachable.class, () -> DevTools.connect(http, "ws://127.0.0.1:" + server.getLocalPort() + "/devtools", java.time.Duration.ZERO));
        } finally {
            http.shutdownNow();
            answer.countDown();
        }
    }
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
