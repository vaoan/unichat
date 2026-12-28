package app.unichat.wire;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A file reaches a window that isn't on this disk as a handle it fetches, never as a path; each handle is its window's. */
class FileHandlesTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    /** A role that answers a file. */
    interface Album {
        Path photo();

        Path page();

        boolean isThePhoto(Path given);
    }

    /** What the album holds: a photo, and a page a stranger sent (HTML, which must never run from the core's address). */
    private record Shelf(Path photo, Path page) implements Album {
        @Override public boolean isThePhoto(Path given) { return photo.equals(given); }
    }

    @TempDir Path dir;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private Path photo;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private WireServer server;

    @BeforeEach
    void start() throws IOException {
        photo = Files.write(dir.resolve("foto.png"), "0123456789".getBytes(StandardCharsets.US_ASCII));
        Path page = Files.writeString(dir.resolve("hola.html"), "<script>steal()</script>");
        server = WireServer.start(Map.of("album", new WireServer.Role(Album.class, new Shelf(photo, page))));
    }

    @AfterEach
    void stop() {
        server.close();
        http.close();
    }

    private HttpResponse<String> call(String window, String files) throws IOException, InterruptedException {
        return call(window, files, "photo", "");
    }

    private HttpResponse<String> call(String window, String files, String method, String args) throws IOException, InterruptedException {
        return call(server.token(), window, files, method, args);
    }

    private HttpResponse<String> call(String token, String window, String files, String method, String args) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(server.address().resolve("rpc"))
                .header("Authorization", "Bearer " + token).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                .header(WireServer.WINDOW, window)
                .POST(HttpRequest.BodyPublishers.ofString("{\"role\":\"album\",\"method\":\"" + method + "\",\"args\":[" + args + "]}"));
        if (!files.isEmpty()) b.header(WireServer.FILES, files);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private String handle(String window) throws IOException, InterruptedException {
        return JSON.readTree(call(window, "handles").body()).path("value").asText();
    }

    private HttpResponse<byte[]> fetch(String window, String id, String range) throws IOException, InterruptedException {
        HttpRequest.Builder b = HttpRequest.newBuilder(server.address().resolve("file/" + id + "?window=" + window))
                .header("Authorization", "Bearer " + server.token());
        if (!range.isEmpty()) b.header("Range", range);
        return http.send(b.GET().build(), HttpResponse.BodyHandlers.ofByteArray());
    }

    @Test
    void aPathTheCoreAnswersIsAHandleToAWebWindowAndThePathNeverCrosses() throws IOException, InterruptedException {
        String body = call("w1", "").body(); // a window that says nothing gets handles
        assertFalse(body.contains(dir.toString()), body);
        String id = JSON.readTree(body).path("value").asText();
        assertEquals(22, id.length(), "128 random bits, URL-safe: " + body);
        assertTrue(id.chars().allMatch(c -> Character.isLetterOrDigit(c) || c == '-' || c == '_'), id);
        assertEquals(id, handle("w1"), "the same file is the same handle");
    }

    /** Its type and size come with the file itself (a HEAD asks for them alone). */
    @Test
    void aHandlesTypeAndSizeComeWithTheFile() throws IOException, InterruptedException {
        String id = handle("w1");
        HttpResponse<Void> head = http.send(HttpRequest.newBuilder(server.address().resolve("file/" + id + "?window=w1"))
                .header("Authorization", "Bearer " + server.token()).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.discarding());
        assertEquals(200, head.statusCode());
        assertEquals("image/png", head.headers().firstValue("Content-Type").orElse(""));
        assertEquals("10", head.headers().firstValue("Content-Length").orElse(""));
    }

    /** A web window names a file by its handle; a path it makes up names nothing (it would read any file of this disk). */
    @Test
    void aWebWindowNamesAFileByItsHandleNeverByAPath() throws IOException, InterruptedException {
        String id = handle("w1");
        assertTrue(JSON.readTree(call("w1", "handles", "isThePhoto", "\"" + id + "\"").body()).path("value").asBoolean());
        JsonNode byPath = JSON.readTree(call("w1", "handles", "isThePhoto", JSON.writeValueAsString(photo.toString())).body());
        assertFalse(byPath.path("ok").asBoolean(), byPath.toString());
        JsonNode another = JSON.readTree(call("w2", "handles", "isThePhoto", "\"" + id + "\"").body());
        assertFalse(another.path("ok").asBoolean(), "another window's handle: " + another);
    }

    /** A file from a chat is a stranger's: one that a browser would run (HTML, SVG) only ever downloads, sandboxed. */
    @Test
    void aStrangersPageIsNeverShownFromTheCoresAddress() throws IOException, InterruptedException {
        String id = JSON.readTree(call("w1", "handles", "page", "").body()).path("value").asText();
        HttpResponse<byte[]> r = fetch("w1", id, "");
        assertEquals(200, r.statusCode());
        assertEquals("application/octet-stream", r.headers().firstValue("Content-Type").orElse(""));
        assertTrue(r.headers().firstValue("Content-Disposition").orElse("").startsWith("attachment"), r.headers().toString());
        assertTrue(r.headers().firstValue("Content-Security-Policy").orElse("").contains("sandbox"), r.headers().toString());
        assertEquals("nosniff", r.headers().firstValue("X-Content-Type-Options").orElse(""));
    }

    @Test
    void aHandleServesItsBytesWithItsTypeAndRanges() throws IOException, InterruptedException {
        String id = handle("w1");
        HttpResponse<byte[]> whole = fetch("w1", id, "");
        assertEquals(200, whole.statusCode());
        assertArrayEquals("0123456789".getBytes(StandardCharsets.US_ASCII), whole.body());
        assertEquals("image/png", whole.headers().firstValue("Content-Type").orElse(""));
        assertEquals("bytes", whole.headers().firstValue("Accept-Ranges").orElse(""));
        assertEquals("nosniff", whole.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertTrue(whole.headers().firstValue("Content-Disposition").orElse("").startsWith("inline"));
        assertTrue(whole.headers().firstValue("Content-Security-Policy").orElse("").contains("sandbox"));
        HttpResponse<byte[]> part = fetch("w1", id, "bytes=2-5");
        assertEquals(206, part.statusCode());
        assertArrayEquals("2345".getBytes(StandardCharsets.US_ASCII), part.body());
        assertEquals("bytes 2-5/10", part.headers().firstValue("Content-Range").orElse(""));
        HttpResponse<byte[]> tail = fetch("w1", id, "bytes=7-");
        assertArrayEquals("789".getBytes(StandardCharsets.US_ASCII), tail.body());
        assertEquals(416, fetch("w1", id, "bytes=20-30").statusCode());
    }

    @Test
    void aHandleIsOnlyItsWindows() throws IOException, InterruptedException {
        String id = handle("w1");
        assertEquals(404, fetch("w2", id, "").statusCode());
    }

    @Test
    void aMadeUpHandleIsNotFound() throws IOException, InterruptedException {
        handle("w1");
        HttpResponse<byte[]> madeUp = fetch("w1", "A".repeat(22), "");
        HttpResponse<byte[]> other = fetch("w1", "..%2F..%2Fetc%2Fpasswd", "");
        assertEquals(404, madeUp.statusCode());
        assertEquals(404, other.statusCode());
        assertArrayEquals(madeUp.body(), other.body());
    }

    @Test
    void aHandleNeedsTheToken() throws IOException, InterruptedException {
        String id = handle("w1");
        HttpResponse<byte[]> r = http.send(HttpRequest.newBuilder(server.address().resolve("file/" + id + "?window=w1")).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
        assertEquals(401, r.statusCode());
    }

    @Test
    void theJavaWindowStillGetsPaths() throws IOException, InterruptedException {
        assertEquals(photo.toString(), JSON.readTree(call("w1", "paths").body()).path("value").asText());
        assertTrue(JSON.readTree(call("w1", "paths", "isThePhoto", JSON.writeValueAsString(photo.toString())).body()).path("value").asBoolean());
        try (WireClient c = WireClient.connect(server.address(), server.token())) {
            assertEquals(photo, c.role("album", Album.class).photo());
        }
    }

    /**
     * Paths are only for the Java window on this disk, whose token is in the core's owner-only link: a page's session
     * (a code traded at {@code /session}) asking for them still gets handles, and what is never served stays so.
     */
    @Test
    void aPagesSessionNeverGetsPathsByAskingForThem() throws IOException, InterruptedException {
        String code = server.oneTimeCode(Duration.ofMinutes(1));
        HttpResponse<String> traded = http.send(HttpRequest.newBuilder(server.address().resolve("session"))
                .header("Origin", server.address().toString().replaceAll("/$", ""))
                .POST(HttpRequest.BodyPublishers.ofString("{\"code\":\"" + code + "\"}")).build(), HttpResponse.BodyHandlers.ofString());
        String token = JSON.readTree(traded.body()).path("token").asText();
        assertFalse(token.isEmpty(), traded.body());
        String given = JSON.readTree(call(token, "w1", "paths", "photo", "").body()).path("value").asText();
        assertFalse(given.contains(photo.getFileName().toString()), "a handle, never the path: " + given);
        assertFalse(JSON.readTree(call(token, "w1", "paths", "isThePhoto", JSON.writeValueAsString(photo.toString())).body())
                .path("value").asBoolean(), "a path it sends names nothing");
    }

    /** A clock the test moves. */
    private static final class Moving extends Clock {
        private Instant now = Instant.parse("2026-12-21T12:00:00Z");

        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }

        @Override public Clock withZone(java.time.ZoneId zone) { return this; }

        @Override public Instant instant() { return now; }
    }

    @Test
    void anExpiredHandleIsGone() throws IOException {
        Moving clock = new Moving();
        FileHandles h = new FileHandles(10, Duration.ofHours(1), clock);
        String id = h.handle("w", photo);
        clock.now = clock.now.plus(Duration.ofMinutes(59));
        assertNotNull(h.open("w", id), "used within its life");
        clock.now = clock.now.plus(Duration.ofMinutes(59));
        assertNotNull(h.open("w", id), "its life counts from its last use");
        clock.now = clock.now.plus(Duration.ofMinutes(61));
        assertNull(h.open("w", id));
    }

    @Test
    void pastTheLimitTheOldestHandleGoes() throws IOException {
        FileHandles h = new FileHandles(2, Duration.ofHours(1), Clock.systemUTC());
        String a = h.handle("w", Files.writeString(dir.resolve("a.txt"), "a"));
        String b = h.handle("w", Files.writeString(dir.resolve("b.txt"), "b"));
        h.open("w", a); // a used last: b is the oldest now
        h.handle("w", Files.writeString(dir.resolve("c.txt"), "c"));
        assertNotNull(h.open("w", a));
        assertNull(h.open("w", b));
        assertEquals(a, h.handle("w", dir.resolve("a.txt")), "the same file is the same handle");
    }

    @Test
    void aWindowThatGoesTakesItsHandlesWithIt() throws IOException {
        FileHandles h = new FileHandles(10, Duration.ofHours(1), Clock.systemUTC());
        String id = h.handle("w", photo);
        h.gone("w");
        assertNull(h.open("w", id));
    }

    /** A file's type by its name comes from the one table ({@code model/MimeTypes}); only what a browser shows is shown. */
    @Test
    void aFilesTypeIsTheTablesWhenABrowserShowsIt() {
        assertEquals("audio/ogg", FileHandles.type(Path.of("nota.opus")));
        assertEquals("image/avif", FileHandles.type(Path.of("foto.AVIF")));
        assertEquals("image/jpeg", FileHandles.type(Path.of("foto.jpeg")));
        assertEquals("application/octet-stream", FileHandles.type(Path.of("dibujo.svg")), "an SVG runs scripts");
        assertEquals("application/octet-stream", FileHandles.type(Path.of("informe.pdf")));
    }
}
