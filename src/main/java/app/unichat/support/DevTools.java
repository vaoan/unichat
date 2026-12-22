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

    private DevTools(HttpClient http, String url) throws IOException, InterruptedException {
        try {
            socket = http.newWebSocketBuilder().buildAsync(URI.create(url), this).get(5, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new Unreachable(e);
        }
    }

    /** Connects to {@code url} (a {@code webSocketDebuggerUrl}) within 5 seconds. */
    public static DevTools connect(HttpClient http, String url) throws IOException, InterruptedException {
        return new DevTools(http, url);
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
