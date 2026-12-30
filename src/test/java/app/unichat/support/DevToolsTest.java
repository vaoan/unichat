package app.unichat.support;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A debugging socket that never opens says so as its own failure (the sign-in tells the person in their words). */
class DevToolsTest {
    /**
     * {@code WebBarsUiTest} failed under load with "The browser's debugging socket didn't open": every connection had
     * 5 seconds, a guess, and the tests' own Chrome took longer. The tests connect with no limit of their own.
     */
    @Test
    void aSocketSlowToOpenIsWaitedForWithNoLimit() throws Exception {
        try (HttpClient http = HttpClient.newHttpClient(); HeldHandshake chrome = new HeldHandshake()) {
            java.util.concurrent.CompletableFuture<DevTools> opened = new java.util.concurrent.CompletableFuture<>();
            Thread connecting = Thread.ofPlatform().name("connecting").start(() -> {
                try {
                    opened.complete(DevTools.connect(http, chrome.url()));
                } catch (java.io.IOException | InterruptedException | RuntimeException e) {
                    opened.completeExceptionally(e);
                }
            });
            try {
                while (connecting.isAlive() && !HeldHandshake.waitingOnAFuture(connecting, false)) Thread.onSpinWait();
                assertTrue(HeldHandshake.waitingOnAFuture(connecting, false), "it waits for the socket with no deadline of its own: " + opened);
            } finally {
                chrome.answer(); // before the client closes: close() waits for a handshake still going
                var _ = opened.thenAccept(DevTools::close); // and for a socket open: one nobody waits for any more is closed
            }
            try (DevTools tools = opened.get()) {
                assertNotNull(tools, "open once it answers");
            }
        }
    }

    @Test
    void aSocketThatOpensAfterItsWaiterWasInterruptedIsClosed() throws Exception {
        HttpClient http = HttpClient.newHttpClient(); // NOPMD: CloseResource, ended with shutdownNow: close() would wait for the handshake held
        try (HeldHandshake chrome = new HeldHandshake()) {
            java.util.concurrent.CompletableFuture<DevTools> opened = new java.util.concurrent.CompletableFuture<>();
            Thread connecting = Thread.ofPlatform().name("connecting").start(() -> {
                try {
                    opened.complete(DevTools.connect(http, chrome.url()));
                } catch (java.io.IOException | InterruptedException | RuntimeException e) {
                    opened.completeExceptionally(e);
                }
            });
            while (connecting.isAlive() && !HeldHandshake.waitingOnAFuture(connecting, false)) Thread.onSpinWait();
            connecting.interrupt(); // as JUnit's limit ends a test waiting with no limit of its own
            java.util.concurrent.ExecutionException stopped = assertThrows(java.util.concurrent.ExecutionException.class, opened::get);
            assertInstanceOf(InterruptedException.class, stopped.getCause(), "it ends as interrupted");
            chrome.answer();
            chrome.left().get(); // the socket that opened after is closed, not left on the client for good
        } finally {
            http.shutdownNow();
        }
    }

    @Test
    void aSocketNotOpenWithinItsPatienceIsUnreachable() throws Exception {
        HttpClient http = HttpClient.newHttpClient(); // NOPMD: CloseResource, ended with shutdownNow: close() would wait for the handshake held
        try (HeldHandshake chrome = new HeldHandshake()) {
            assertThrows(DevTools.Unreachable.class, () -> DevTools.connect(http, chrome.url(), java.time.Duration.ZERO));
            chrome.answer();
            chrome.left().get(); // the socket that opened after its patience is closed, not left open for good
        } finally {
            http.shutdownNow();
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
