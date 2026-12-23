package app.unichat.wire;

import app.unichat.support.Numbers;
import com.sun.net.httpserver.HttpExchange;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;

/** A file a handle names, sent to its window: whole or a range of it, streamed, never read whole into memory. */
final class FileServing {
    /** The type of what a browser must never show or run: it only downloads it. */
    static final String BYTES = "application/octet-stream";

    private FileServing() {}

    /** A range asked for, from {@code first} to {@code last}, both included. */
    private record Range(long first, long last) {
        long length() { return last - first + 1; }
    }

    /** {@code GET} or {@code HEAD} of {@code file}: 200, 206 for a range, 416 for one past its end. */
    static void send(HttpExchange x, FileHandles.Opened file) throws IOException {
        long size = Files.size(file.path());
        boolean shown = !BYTES.equals(file.type());
        x.getResponseHeaders().set("Content-Type", file.type());
        x.getResponseHeaders().set("Content-Disposition", shown ? "inline" : "attachment");
        // A stranger's file: nothing in it runs, whatever a browser makes of it.
        x.getResponseHeaders().set("Content-Security-Policy", "sandbox; default-src 'none'; frame-ancestors 'self'");
        x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
        x.getResponseHeaders().set("Referrer-Policy", "no-referrer");
        x.getResponseHeaders().set("Cache-Control", "private, no-store");
        x.getResponseHeaders().set("Accept-Ranges", "bytes");
        String asked = x.getRequestHeaders().getFirst("Range");
        Range range = asked == null ? new Range(0, size - 1) : range(asked, size);
        if (range == null) {
            x.getResponseHeaders().set("Content-Range", "bytes */" + size);
            x.sendResponseHeaders(416, -1);
            return;
        }
        int status = asked == null ? 200 : 206;
        if (asked != null) x.getResponseHeaders().set("Content-Range", "bytes " + range.first() + "-" + range.last() + "/" + size);
        boolean head = "HEAD".equals(x.getRequestMethod());
        if (head) {
            x.getResponseHeaders().set("Content-Length", String.valueOf(range.length()));
            x.sendResponseHeaders(status, -1);
            return;
        }
        x.sendResponseHeaders(status, range.length() == 0 ? -1 : range.length());
        try (InputStream in = Files.newInputStream(file.path()); OutputStream out = x.getResponseBody()) { // 64 KiB at a time: lesson-ok: http-answer-whole
            in.skipNBytes(range.first());
            byte[] buffer = new byte[64 * 1024];
            long left = range.length();
            while (left > 0) {
                int read = in.read(buffer, 0, (int) Math.min(buffer.length, left));
                if (read < 0) break; // the file got shorter meanwhile: what there was
                out.write(buffer, 0, read);
                left -= read;
            }
        }
    }

    /** {@code bytes=a-b}, {@code bytes=a-} or {@code bytes=-n} within {@code size}; null for anything else or past the end. */
    private static @Nullable Range range(String asked, long size) {
        if (!asked.startsWith("bytes=") || asked.indexOf(',') >= 0) return null;
        String spec = asked.substring(6).trim();
        int dash = spec.indexOf('-');
        if (dash < 0) return null;
        Long from = dash == 0 ? null : Numbers.longOf(spec.substring(0, dash));
        Long to = dash == spec.length() - 1 ? null : Numbers.longOf(spec.substring(dash + 1));
        if (from == null) { // the last n bytes
            if (to == null || to <= 0 || size == 0) return null;
            return new Range(Math.max(0, size - to), size - 1);
        }
        long last = to == null || to >= size ? size - 1 : to;
        if (from < 0 || from >= size || last < from) return null;
        return new Range(from, last);
    }
}
