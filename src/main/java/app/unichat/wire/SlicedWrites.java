package app.unichat.wire;

import com.sun.net.httpserver.HttpExchange;

import java.io.IOException;
import java.io.OutputStream;

/**
 * How the core writes to a window's connection: in slices of {@link #SLICE}, never a whole answer at once. The JDK's
 * server keeps one buffer per connection and grows it to twice the biggest single write it was given
 * ({@code sun.net.httpserver.Request.WriteStream}), for as long as the connection lives: one 6.5 MB chat list written
 * whole left 13 MB on every connection a window kept open, and a burst of calls ran the core out of memory.
 */
final class SlicedWrites {
    /** The most handed to the connection at once: the JDK's own buffer in front of it is 8 KiB. */
    static final int SLICE = 8 * 1024;

    private SlicedWrites() {}

    /** Answers {@code x} with {@code status} and {@code body} (its headers already set). */
    static void send(HttpExchange x, int status, byte[] body) throws IOException {
        x.sendResponseHeaders(status, body.length == 0 ? -1 : body.length);
        write(x.getResponseBody(), body); // the one way: lesson-ok: http-answer-whole
    }

    /** Writes {@code bytes} to {@code out} a slice at a time. */
    static void write(OutputStream out, byte[] bytes) throws IOException {
        for (int at = 0; at < bytes.length; at += SLICE) out.write(bytes, at, Math.min(SLICE, bytes.length - at));
    }
}
