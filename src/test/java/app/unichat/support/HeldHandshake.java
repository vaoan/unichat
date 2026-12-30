package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.Base64;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

/**
 * A WebSocket server on loopback that answers its one handshake only once {@link #answer} is called: a Chrome slow to
 * open its debugging socket, as on a loaded machine. Closing it answers too, so a handshake still going completes; the
 * client still closes the socket it gets ({@code HttpClient.close()} waits for an open one).
 */
public final class HeldHandshake implements AutoCloseable {
    private static final String GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final String KEY_HEADER = "Sec-WebSocket-Key:";
    private final ServerSocket server;
    private final CountDownLatch answer = new CountDownLatch(1);
    private final CompletableFuture<Void> left = new CompletableFuture<>();

    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "a fake on 127.0.0.1, inside the test")
    public HeldHandshake() throws IOException {
        server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread.ofVirtual().name("held-handshake").start(this::serve);
    }

    /** Its address, as a debugging socket's. */
    public String url() {
        return "ws://127.0.0.1:" + server.getLocalPort() + "/devtools";
    }

    /** Completes once the client that connected closed its socket (or the server ended). */
    public CompletableFuture<Void> left() {
        return left;
    }

    /** Lets the handshake be answered. */
    public void answer() {
        answer.countDown();
    }

    private void serve() {
        try (Socket s = server.accept();
             BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.US_ASCII))) {
            String key = "";
            for (String line = in.readLine(); line != null && !line.isEmpty(); line = in.readLine()) {
                if (line.regionMatches(true, 0, KEY_HEADER, 0, KEY_HEADER.length())) key = line.substring(KEY_HEADER.length()).trim();
            }
            answer.await();
            s.getOutputStream().write(("HTTP/1.1 101 Switching Protocols\r\nUpgrade: websocket\r\nConnection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + acceptOf(key) + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            s.getOutputStream().flush();
            var _ = in.read(); // held open until the client goes
        } catch (IOException | InterruptedException ended) {
            // the test is over
        } finally {
            left.complete(null);
        }
    }

    @SuppressFBWarnings(value = "WEAK_MESSAGE_DIGEST_SHA1", justification = "the WebSocket handshake's own accept key is a SHA-1 (RFC 6455)")
    private static String acceptOf(String key) {
        try {
            return Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + GUID).getBytes(StandardCharsets.US_ASCII))); // lgtm[java/potentially-weak-cryptographic-algorithm] the WebSocket handshake's own accept key is a SHA-1 (RFC 6455)
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Whether {@code t} is parked waiting for a future: {@code timed}, with a deadline of its own, or with none. */
    public static boolean waitingOnAFuture(Thread t, boolean timed) {
        return t.getState() == (timed ? Thread.State.TIMED_WAITING : Thread.State.WAITING) && Arrays.stream(t.getStackTrace())
                .anyMatch(f -> (timed ? "timedGet" : "waitingGet").equals(f.getMethodName()) && f.getClassName().endsWith("CompletableFuture"));
    }

    @Override
    public void close() throws IOException {
        answer();
        server.close();
    }
}
