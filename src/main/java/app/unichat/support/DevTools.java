package app.unichat.support;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

/**
 * A connection to a Chromium browser's debugging socket, one request at a time, each with a deadline: what arrives
 * that isn't an answer (an event, {@code {"method":…}}) is passed over.
 */
public final class DevTools implements WebSocket.Listener, AutoCloseable {
    /** The socket didn't open. */
    public static final class Unreachable extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Unreachable(Throwable cause) {
            super("The browser's debugging socket didn't open", cause);
        }
    }

    /** No answer came in time, or the socket closed first. */
    public static final class Silent extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Silent(Throwable cause) {
            super("The browser didn't answer", cause);
        }
    }

    private final StringBuilder text = new StringBuilder(); // NOPMD: AvoidStringBufferField, one message's parts, emptied once it is whole
    private final WebSocket socket;
    private volatile CompletableFuture<String> answer = new CompletableFuture<>();

    /** The most one answer may hold: a page can't fill the core's memory through Chrome. */
    static final int MOST_CHARS = 16 << 20;

    private DevTools(WebSocket socket) {
        this.socket = socket;
    }

    /** Over a socket already open (a test's). */
    static DevTools over(WebSocket socket) {
        return new DevTools(socket);
    }

    private DevTools(HttpClient http, String url, @Nullable Duration patience) throws IOException, InterruptedException {
        CompletableFuture<WebSocket> opening = http.newWebSocketBuilder().buildAsync(URI.create(url), this);
        try {
            socket = patience == null ? opening.get() : opening.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException e) {
            throw new Unreachable(e);
        } catch (TimeoutException e) {
            closeLate(opening);
            throw new Unreachable(e);
        } catch (InterruptedException e) {
            closeLate(opening);
            throw e;
        }
    }

    /** A socket that opens after its wait was given up on (its patience, or the waiter interrupted) isn't left open. */
    private static void closeLate(CompletableFuture<WebSocket> opening) {
        var _ = opening.thenAccept(WebSocket::abort);
    }

    /** Connects to {@code url} (a {@code webSocketDebuggerUrl}), however long it takes (or the socket's refusal). */
    public static DevTools connect(HttpClient http, String url) throws IOException, InterruptedException {
        return new DevTools(http, url, null);
    }

    /** Connects to {@code url} (a {@code webSocketDebuggerUrl}) within {@code patience}. */
    public static DevTools connect(HttpClient http, String url, Duration patience) throws IOException, InterruptedException {
        return new DevTools(http, url, patience);
    }

    /** Sends {@code message} and gives its answer, as it came, however long it takes (or the socket's end). */
    public String call(String message) throws IOException, InterruptedException {
        CompletableFuture<String> next = new CompletableFuture<>();
        answer = next;
        var _ = socket.sendText(message, true);
        try {
            return next.get();
        } catch (ExecutionException e) {
            throw new Silent(e);
        }
    }

    /** Sends {@code message} and gives its answer, as it came, within {@code patience}. */
    public String call(String message, Duration patience) throws IOException, InterruptedException {
        CompletableFuture<String> next = new CompletableFuture<>();
        answer = next;
        var _ = socket.sendText(message, true);
        try {
            return next.get(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new Silent(e);
        }
    }

    @Override public @Nullable CompletionStage<?> onText(WebSocket w, CharSequence data, boolean last) {
        if (text.length() + data.length() > MOST_CHARS) {
            text.setLength(0);
            answer.completeExceptionally(new IOException("Chrome's answer is too big"));
            w.abort();
            return null;
        }
        text.append(data);
        if (last) {
            String whole = text.toString();
            text.setLength(0);
            if (!whole.startsWith("{\"method\"")) answer.complete(whole); // an event isn't the answer awaited
        }
        w.request(1);
        return null;
    }

    @Override public @Nullable CompletionStage<?> onClose(WebSocket w, int code, String reason) {
        answer.completeExceptionally(new IOException("closed"));
        return null;
    }

    @Override public void onError(WebSocket w, Throwable e) {
        answer.completeExceptionally(e);
    }

    @Override public void close() {
        socket.abort();
    }
}
