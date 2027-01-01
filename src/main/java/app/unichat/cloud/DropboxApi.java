package app.unichat.cloud;

import app.unichat.support.HttpClients;
import app.unichat.support.I18n;
import app.unichat.support.Requests;
import com.fasterxml.jackson.core.json.JsonWriteFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Dropbox through its API (v2), with the lasting permission its sign-in gave ({@link DropboxLogin}): each call carries
 * a short-lived token made from it, made again when Dropbox says it expired. The app sees only its own folder
 * (Dropbox/Apps/…), so paths start there. Files over {@link #SINGLE} go up in pieces (an upload session).
 */
public final class DropboxApi implements Storage {
    /** Dropbox's limit for one upload call. */
    static final long SINGLE = 150L * 1024 * 1024;
    private static final int CHUNK = 64 * 1024 * 1024;
    /** Its header takes JSON in plain ASCII only: "Ñandú.jpg" goes as \\u escapes. */
    private static final JsonMapper JSON = json();

    private static JsonMapper json() {
        return JsonMapper.builder().enable(JsonWriteFeature.ESCAPE_NON_ASCII).build();
    }

    private final String appKey;
    private final String refresh;
    private final String api;
    private final String content;
    private final String tokenUrl;
    private final long single;
    private final int chunk;
    private volatile @Nullable String access;

    public DropboxApi(String appKey, String refreshToken) {
        this(appKey, refreshToken, "https://api.dropboxapi.com", "https://content.dropboxapi.com", DropboxLogin.TOKEN, SINGLE, CHUNK);
    }

    DropboxApi(String appKey, String refreshToken, String api, String content, String tokenUrl, long single, int chunk) {
        this.appKey = appKey;
        this.refresh = refreshToken;
        this.api = api;
        this.content = content;
        this.tokenUrl = tokenUrl;
        this.single = single;
        this.chunk = chunk;
    }

    @Override
    public void check() throws IOException {
        var _ = who();
    }

    /** The account's email, to say who's connected: the same answer that says the login works. */
    @Override
    public String who() throws IOException {
        return rpc("/2/users/get_current_account", null).path("email").asText("");
    }

    @Override
    public boolean exists(String path) throws IOException {
        return metadata(path) != null;
    }

    @Override
    public @Nullable String stamp(String path) throws IOException {
        JsonNode m = metadata(path);
        return m == null ? null : m.path("rev").asText(m.path("id").asText(""));
    }

    /** Dropbox gives a file's size and its own content hash ({@link Checksums#DROPBOX}). */
    @Override
    public @Nullable RemoteFile info(String path) throws IOException {
        JsonNode m = metadata(path);
        if (m == null) return null;
        String hash = m.path("content_hash").asText(null);
        return new RemoteFile(m.path("size").asLong(-1), hash == null ? null : Checksums.DROPBOX, hash);
    }

    private @Nullable JsonNode metadata(String path) throws IOException {
        try {
            return rpc("/2/files/get_metadata", JSON.createObjectNode().put("path", abs(path)));
        } catch (Missing gone) {
            return null;
        }
    }

    /** Page after page: Dropbox gives a folder's names in pieces, {@code has_more} until the last. */
    @Override
    public java.util.List<String> list(String dir) throws IOException {
        JsonNode page;
        try {
            page = rpc("/2/files/list_folder", JSON.createObjectNode().put("path", abs(dir)));
        } catch (Missing gone) {
            return java.util.List.of();
        }
        java.util.List<String> out = new java.util.ArrayList<>();
        while (true) {
            for (JsonNode n : page.path("entries")) out.add(n.path("name").asText());
            if (!page.path("has_more").asBoolean(false)) return out;
            page = rpc("/2/files/list_folder/continue", JSON.createObjectNode().put("cursor", page.path("cursor").asText()));
        }
    }

    @Override
    public void mkdirs(String dir) throws IOException {
        // Uploading makes the folders it needs; this one only makes sure an empty one exists.
        try {
            rpc("/2/files/create_folder_v2", JSON.createObjectNode().put("path", abs(dir)).put("autorename", false));
        } catch (Conflict alreadyThere) {
            // fine
        }
    }

    /** {@code delete_v2} takes a folder with all in it; not found is fine. */
    @Override
    public void delete(String path) throws IOException {
        Storage.deletable(path);
        try {
            rpc("/2/files/delete_v2", JSON.createObjectNode().put("path", abs(path)));
        } catch (Missing gone) {
            // nothing there: fine
        }
    }

    /** {@code move_v2} without autorename: Dropbox refuses (to/conflict) rather than replace what's at {@code to}. */
    @Override
    public void move(String from, String to) throws IOException {
        Storage.deletable(from);
        Storage.deletable(to);
        try {
            rpc("/2/files/move_v2", JSON.createObjectNode().put("from_path", abs(from)).put("to_path", abs(to)).put("autorename", false));
        } catch (Conflict taken) {
            throw new IOException(I18n.t("cloud.error.moveTaken", to), taken);
        } catch (Missing gone) {
            throw new IOException(I18n.t("cloud.error.moveNothing", from), gone);
        }
    }

    @Override
    public void put(String path, Path file) throws IOException {
        put(path, file, null);
    }

    @Override
    public void put(String path, Path file, java.util.function.@Nullable LongConsumer sent) throws IOException {
        long size = Files.size(file);
        if (size <= single) {
            upload(path, CountingBody.of(HttpRequest.BodyPublishers.ofFile(file), sent));
            return;
        }
        try (InputStream in = Files.newInputStream(file)) {
            String session = send(content + "/2/files/upload_session/start", JSON.createObjectNode().put("close", false),
                    piece(in.readNBytes(chunk), 0, sent)).path("session_id").asText();
            long offset = chunk;
            while (offset + chunk < size) {
                ObjectNode arg = JSON.createObjectNode().put("close", false);
                arg.putObject("cursor").put("session_id", session).put("offset", offset);
                send(content + "/2/files/upload_session/append_v2", arg, piece(in.readNBytes(chunk), offset, sent));
                offset += chunk;
            }
            ObjectNode arg = JSON.createObjectNode();
            arg.putObject("cursor").put("session_id", session).put("offset", offset);
            arg.putObject("commit").put("path", abs(path)).put("mode", "overwrite").put("mute", true);
            send(content + "/2/files/upload_session/finish", arg, piece(in.readAllBytes(), offset, sent));
        }
    }

    /** One piece of a session upload, counting on from the {@code before} bytes already gone. */
    private static HttpRequest.BodyPublisher piece(byte[] data, long before, java.util.function.@Nullable LongConsumer sent) {
        return CountingBody.of(HttpRequest.BodyPublishers.ofByteArray(data), sent == null ? null : n -> sent.accept(before + n));
    }

    @Override
    public void put(String path, byte[] data) throws IOException {
        upload(path, HttpRequest.BodyPublishers.ofByteArray(data));
    }

    private void upload(String path, HttpRequest.BodyPublisher body) throws IOException {
        send(content + "/2/files/upload", JSON.createObjectNode().put("path", abs(path)).put("mode", "overwrite").put("mute", true), body);
    }

    @Override
    public boolean get(String path, Path target) throws IOException {
        HttpResponse<InputStream> r = authorized(download(path), HttpResponse.BodyHandlers.ofInputStream());
        if (r.statusCode() != 200) {
            byte[] error;
            try (InputStream in = r.body()) {
                error = in.readNBytes(64 * 1024); // an error's JSON, never a file
            }
            IOException failed = failure(r.statusCode(), error);
            if (failed instanceof Missing) return false;
            throw failed;
        }
        Storage.save(r.body(), target);
        return true;
    }

    @Override
    public byte @Nullable [] get(String path) throws IOException {
        try {
            return call(download(path), HttpResponse.BodyHandlers.ofByteArray());
        } catch (Missing gone) {
            return null;
        }
    }

    private HttpRequest.Builder download(String path) throws IOException {
        return Requests.to(URI.create(content + "/2/files/download"))
                .header("Dropbox-API-Arg", arg(JSON.createObjectNode().put("path", abs(path))))
                .POST(HttpRequest.BodyPublishers.noBody());
    }

    /** A call with JSON in and out (or no arguments: {@code null}). */
    private JsonNode rpc(String endpoint, @Nullable ObjectNode args) throws IOException {
        byte[] out = call(Requests.to(URI.create(api + endpoint)).timeout(WebDav.ANSWER)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(args == null ? "null" : JSON.writeValueAsString(args))),
                HttpResponse.BodyHandlers.ofByteArray());
        return JSON.readTree(out);
    }

    /** A content call: the arguments in the header, the file in the body. */
    private JsonNode send(String url, ObjectNode args, HttpRequest.BodyPublisher body) throws IOException {
        byte[] out = call(Requests.to(URI.create(url)).header("Dropbox-API-Arg", arg(args))
                .header("Content-Type", "application/octet-stream").POST(body), HttpResponse.BodyHandlers.ofByteArray());
        return JSON.readTree(out);
    }

    private static String arg(ObjectNode args) throws IOException {
        return JSON.writeValueAsString(args);
    }

    private byte[] call(HttpRequest.Builder b, HttpResponse.BodyHandler<byte[]> handler) throws IOException {
        HttpResponse<byte[]> r = authorized(b, handler);
        if (r.statusCode() == 200) return r.body();
        throw failure(r.statusCode(), r.body());
    }

    /** With today's token; once more with a new one if Dropbox says it expired. */
    private <T> HttpResponse<T> authorized(HttpRequest.Builder b, HttpResponse.BodyHandler<T> handler) throws IOException {
        HttpResponse<T> r = send(b, handler, token(false));
        if (r.statusCode() != 401) return r;
        if (r.body() instanceof InputStream unread) unread.close(); // NOPMD: CloseResource, closed right here
        return send(b, handler, token(true));
    }

    /**
     * What an answer other than 200 means: not there, already there, or why, in the person's words. A 401 says to connect
     * again only when Dropbox says the token itself is no good (with a fresh one just made: the permission is gone); any
     * other 401 (a proxy's page, a body cut short) is a passing failure, tried again at the next round.
     */
    private static IOException failure(int code, byte[] body) {
        String summary = code == 409 || code == 401 ? summary(body) : "";
        if (summary.contains("not_found")) return new Missing();
        if (summary.contains("conflict")) return new Conflict();
        return new IOException(code == 401 && (summary.startsWith("invalid_access_token") || summary.startsWith("expired_access_token")
                || summary.startsWith("missing_scope")) // a scope the app uses now wasn't granted: only connecting again grants it
                ? I18n.t("cloud.error.dropboxLogin")
                : summary.contains("insufficient_space") ? I18n.t("cloud.error.full")
                : I18n.t("cloud.error.server", code + (summary.isEmpty() ? "" : " " + summary)));
    }

    /** The longest {@code error_summary} said: a tag path ("path/not_found/.."), never a page. */
    static final int SUMMARY_MOST = 120;

    /**
     * Dropbox's {@code error_summary}, or "" when the body isn't its JSON: only the characters of a tag path, at most
     * {@link #SUMMARY_MOST} (whatever answered a 401 on the way, a proxy, puts no page or line breaks in a notice or a log).
     */
    static String summary(byte[] body) {
        String s;
        try {
            s = JSON.readTree(body).path("error_summary").asText("");
        } catch (IOException e) {
            return "";
        }
        String kept = s.replaceAll("[^A-Za-z0-9_/.\\-]", "");
        return kept.length() > SUMMARY_MOST ? kept.substring(0, SUMMARY_MOST) : kept;
    }

    private <T> HttpResponse<T> send(HttpRequest.Builder b, HttpResponse.BodyHandler<T> handler, String token) throws IOException {
        return Http.send(HttpClients.Kind.SIGNED.client(), b.copy().header("Authorization", "Bearer " + token).build(), handler);
    }

    /** A short-lived token from the lasting permission: kept until Dropbox says it expired. */
    private synchronized String token(boolean fresh) throws IOException {
        if (access != null && !fresh) return access;
        String form = "grant_type=refresh_token&refresh_token=" + app.unichat.support.Urls.enc(refresh)
                + "&client_id=" + app.unichat.support.Urls.enc(appKey);
        HttpResponse<String> r = Http.send(HttpClients.Kind.SIGNED.client(), Requests.to(URI.create(tokenUrl)).timeout(WebDav.ANSWER)
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(HttpRequest.BodyPublishers.ofString(form)).build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() != 200) throw new IOException(refused(r.body()) ? I18n.t("cloud.error.dropboxLogin")
                : I18n.t("cloud.error.server", r.statusCode())); // a 429 or a 503 passes: the permission is still there
        String t = JSON.readTree(r.body()).path("access_token").asText(null);
        if (t == null) throw new IOException(I18n.t("cloud.error.server", r.statusCode()));
        access = t;
        return t;
    }

    /**
     * Whether the token server said only connecting again helps: the lasting permission is gone (OAuth's invalid_grant:
     * revoked or expired), or the app isn't one it takes (invalid_client: its key changed or the app disabled;
     * unauthorized_client).
     */
    private static boolean refused(String body) {
        try {
            return switch (JSON.readTree(body).path("error").asText("")) {
                case "invalid_grant", "invalid_client", "unauthorized_client" -> true;
                default -> false;
            };
        } catch (IOException e) {
            return false;
        }
    }

    /** Not there: an answer, not a failure. */
    static final class Missing extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Missing() {
            super("missing");
        }
    }

    /** Already there (a folder): fine. */
    static final class Conflict extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Conflict() {
            super("conflict");
        }
    }

    private static String abs(String path) {
        return path.startsWith("/") ? path : "/" + path;
    }
}
