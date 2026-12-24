package app.unichat.matrix;

import app.unichat.support.Requests;
import app.unichat.support.I18n;
import app.unichat.support.PathParts;
import app.unichat.support.Urls;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;

/** Thin blocking wrapper over the Matrix Client-Server API. Thread-safe. */
final class MatrixClient {
    static final String CLIENT = "/_matrix/client/v3";
    static final ObjectMapper JSON = new ObjectMapper();
    static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(30);

    private volatile HttpClient http;
    private final String baseUrl;
    private final @Nullable String accessToken;

    MatrixClient(String baseUrl, String accessToken) {
        this(newHttpClient(), baseUrl, accessToken);
    }

    MatrixClient(HttpClient http, String baseUrl, @Nullable String accessToken) {
        this.http = http;
        this.baseUrl = stripSlash(baseUrl);
        this.accessToken = accessToken;
    }

    static HttpClient newHttpClient() {
        // No connectTimeout: the JDK's pooled connection keeps its connect timer, and the timer the exchange that opened it,
        // with its whole response (the first full /sync's 78 MB, for as long as the connection lived). Each request has its
        // own timeout, started before it connects, which covers connecting.
        return HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
    }

    String baseUrl() { return baseUrl; }

    static String stripSlash(String url) {
        String u = url.trim();
        while (u.endsWith("/")) u = u.substring(0, u.length() - 1);
        return u;
    }

    JsonNode get(String path) throws IOException { return request("GET", path, null, DEFAULT_TIMEOUT); }
    JsonNode post(String path, @Nullable Object body) throws IOException { return request("POST", path, body, DEFAULT_TIMEOUT); }
    JsonNode put(String path, @Nullable Object body) throws IOException { return request("PUT", path, body, DEFAULT_TIMEOUT); }
    JsonNode delete(String path) throws IOException { return request("DELETE", path, null, DEFAULT_TIMEOUT); }

    /** Sends one event to a room; the answer holds its {@code event_id}. */
    JsonNode sendEvent(String roomId, String type, String txnId, Object content) throws IOException {
        return put(CLIENT + "/rooms/" + Urls.enc(roomId) + "/send/" + Urls.enc(type) + "/" + Urls.enc(txnId), content);
    }

    JsonNode join(String roomId) throws IOException {
        return post(CLIENT + "/join/" + Urls.enc(roomId), null);
    }

    /** Sends a JSON request; {@code path} starts with {@code /_matrix/...}. Throws {@link MatrixException} on non-2xx. */
    JsonNode request(String method, String path, @Nullable Object given, Duration timeout) throws IOException {
        HttpResponse<byte[]> resp = send(build(method, path, given, timeout), HttpResponse.BodyHandlers.ofByteArray());
        return parse(resp.statusCode(), resp.body());
    }

    /** What reads an answer's body as it arrives. */
    @FunctionalInterface
    interface BodyReader { void read(InputStream body) throws IOException; }

    /**
     * A GET as {@link #request}, its answer handed to {@code reader} as it arrives, never whole in memory (a whole
     * /sync is tens of MB, and a tree of it hundreds). A refusal throws {@link MatrixException} as there.
     */
    void stream(String path, Duration timeout, BodyReader reader) throws IOException {
        HttpResponse<InputStream> resp = send(build("GET", path, null, timeout), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = resp.body()) {
            requireOk(resp.statusCode(), in);
            reader.read(in);
        } catch (InterruptedIOException e) {
            throw e;
        } catch (IOException e) {
            // An interrupt while the body arrives (waking, stopping) is said as send() says one before it.
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException("interrupted"); // NOPMD: PreserveStackTrace, as send()
            throw e;
        }
    }

    private HttpRequest build(String method, String path, @Nullable Object given, Duration timeout) throws IOException {
        HttpRequest.Builder b = Requests.to(URI.create(baseUrl + path))
                .timeout(timeout)
                .header("Accept", "application/json");
        if (accessToken != null) b.header("Authorization", "Bearer " + accessToken);
        Object body = given == null && (method.equals("POST") || method.equals("PUT")) ? JSON.createObjectNode() : given;
        if (body != null) {
            b.header("Content-Type", "application/json");
            b.method(method, HttpRequest.BodyPublishers.ofByteArray(JSON.writeValueAsBytes(body)));
        } else {
            b.method(method, HttpRequest.BodyPublishers.noBody());
        }
        return b.build();
    }

    /** A refusal read from a body that streams: thrown as {@link #parse} throws it. */
    private static void requireOk(int status, InputStream in) throws IOException {
        if (status / 100 == 2) return;
        parse(status, in.readAllBytes());
        throw new MatrixException(status, null, "HTTP " + status);
    }

    /** Uploads raw bytes to the media repository; returns the mxc:// content URI. */
    String upload(Path file, String contentType, String fileName) throws IOException {
        return upload(file, contentType, fileName, p -> { });
    }

    /** As {@link #upload(Path, String, String)}, telling {@code progress} how much has gone out (0 to 1). */
    String upload(Path file, String contentType, String fileName, java.util.function.DoubleConsumer progress) throws IOException {
        HttpRequest req = Requests.to(URI.create(baseUrl + "/_matrix/media/v3/upload?filename=" + Urls.enc(fileName)))
                .timeout(Duration.ofMinutes(10))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", contentType)
                .POST(UploadProgress.counting(HttpRequest.BodyPublishers.ofFile(file), progress))
                .build();
        HttpResponse<byte[]> resp = send(req, HttpResponse.BodyHandlers.ofByteArray());
        String uri = parse(resp.statusCode(), resp.body()).path("content_uri").asText(null);
        if (uri == null) throw new MatrixException(resp.statusCode(), null, I18n.t("media.noFileUrl"));
        return uri;
    }

    /**
     * Downloads {@code url} (absolute, or a path relative to the homeserver) into {@code target}.
     * Returns the response Content-Type (may be null).
     */
    @Nullable String download(String url, boolean authenticated, Path target) throws IOException {
        return download(url, authenticated, target, null);
    }

    /** The same, telling {@code progress} how much has arrived (0 to 1) when the server says the size. */
    @Nullable String download(String url, boolean authenticated, Path target,
            java.util.function.@Nullable DoubleConsumer progress) throws IOException {
        String full = url.startsWith("http://") || url.startsWith("https://") ? url : baseUrl + url;
        HttpRequest.Builder b = Requests.to(URI.create(full)).timeout(Duration.ofMinutes(5)).GET();
        if (authenticated && accessToken != null) b.header("Authorization", "Bearer " + accessToken);
        HttpResponse<InputStream> resp = send(b.build(), HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = resp.body()) {
            requireOk(resp.statusCode(), in);
            Files.createDirectories(PathParts.parent(target));
            Path tmp = target.resolveSibling(target.getFileName() + ".part" + Thread.currentThread().threadId());
            long size = resp.headers().firstValueAsLong("Content-Length").orElse(-1);
            try {
                if (progress == null || size <= 0) Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
                else copyTelling(in, tmp, size, progress);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); // lesson-ok: atomic-move (the progress copy writes the temp)
            } catch (IOException | RuntimeException e) {
                // Cut short (network gone, interrupted): the half file is never finished, and its name is this thread's.
                Files.deleteIfExists(tmp);
                throw e;
            }
        }
        return resp.headers().firstValue("Content-Type").orElse(null);
    }

    /** Copies {@code in} to {@code to}, telling each whole percent that arrives (not every packet: a screen shows it). */
    static void copyTelling(InputStream in, Path to, long size, java.util.function.DoubleConsumer progress) throws IOException {
        try (var out = Files.newOutputStream(to)) {
            byte[] buf = new byte[64 * 1024];
            long got = 0;
            int told = -1;
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                got += n;
                int percent = (int) Math.min(100, got * 100 / size);
                if (percent != told) {
                    told = percent;
                    progress.accept(percent / 100.0);
                }
            }
        }
    }

    private <T> HttpResponse<T> send(HttpRequest req, HttpResponse.BodyHandler<T> handler) throws IOException {
        HttpClient c = http; // NOPMD: CloseResource, the client's own, for its whole life
        try {
            return c.send(req, handler);
        } catch (IOException e) {
            // A client whose selector died ("selector manager closed") fails every request from then on: replace it
            // so the next attempt (the sync loop retries) gets a working one.
            if (c.isTerminated()) {
                synchronized (this) {
                    if (http == c) http = newHttpClient();
                }
            }
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("interrupted"); // NOPMD: PreserveStackTrace, an interrupt has no trace worth keeping; a cause would be what LoginTexts.rootMessage shows
        }
    }

    static JsonNode parse(int status, byte @Nullable [] body) throws IOException {
        @Nullable JsonNode json = null;
        if (body != null && body.length > 0) {
            try {
                json = JSON.readTree(body);
            } catch (IOException e) {
                if (status / 100 == 2) throw e;
            }
        }
        if (status / 100 == 2) return json == null ? JSON.createObjectNode() : json;
        String errcode = json == null ? null : json.path("errcode").asText(null);
        String error = json == null ? null : json.path("error").asText(null);
        throw new MatrixException(status, errcode, error != null ? error : "HTTP " + status);
    }
}
