package app.unichat.wire;

import app.unichat.model.Message;
import app.unichat.service.ChatMessaging;
import app.unichat.service.MockChatService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A window that isn't on this disk uploads a file and hands it to the core by its handle, never by a path. */
class UploadsTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CHAT = "!family:demo";
    private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();
    private final MockChatService chats = new MockChatService();

    @TempDir Path folder;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private WireServer server;

    @BeforeEach
    void start() throws IOException {
        server = WireServer.start(Map.of("chat", new WireServer.Role(ChatMessaging.class, chats)), 0, WireServer.Limits.DEFAULT, folder);
    }

    @AfterEach
    void stop() {
        server.close();
        http.close();
    }

    private HttpResponse<String> upload(String window, String name, byte[] bytes) throws IOException, InterruptedException {
        return http.send(HttpRequest.newBuilder(server.address().resolve("upload"))
                .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                .header(WireServer.WINDOW, window).header(WireServer.NAME, URLEncoder.encode(name, StandardCharsets.UTF_8))
                .POST(HttpRequest.BodyPublishers.ofByteArray(bytes)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private JsonNode sendFile(String window, String file) throws IOException, InterruptedException {
        String body = "{\"role\":\"chat\",\"method\":\"sendFile\",\"args\":[\"" + CHAT + "\"," + JSON.writeValueAsString(file) + ",null]}";
        return JSON.readTree(http.send(HttpRequest.newBuilder(server.address().resolve("rpc"))
                .header("Authorization", "Bearer " + server.token()).header(WireServer.CONTRACT, Contract.CURRENT.toString())
                .header(WireServer.WINDOW, window).POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString()).body());
    }

    private Path sent() {
        List<Message> all = chats.messages(CHAT);
        return Path.of(URI.create(String.valueOf(all.get(all.size() - 1).mediaUrl())));
    }

    @Test
    void anUploadComesBackAsAHandleTheCoreCanSend() throws IOException, InterruptedException {
        byte[] bytes = "una foto".getBytes(StandardCharsets.UTF_8);
        HttpResponse<String> r = upload("w1", "foto de mamá.png", bytes);
        assertEquals(200, r.statusCode(), r.body());
        String id = JSON.readTree(r.body()).path("value").asText();
        assertEquals(22, id.length(), r.body());
        assertFalse(r.body().contains(folder.toString()), "no path crosses: " + r.body());
        JsonNode answer = sendFile("w1", id);
        assertTrue(answer.path("ok").asBoolean(), answer.toString());
        Path file = sent();
        assertTrue(file.startsWith(folder.toRealPath()) || file.startsWith(folder), file.toString());
        assertEquals("foto de mamá.png", String.valueOf(file.getFileName()));
        assertArrayEquals(bytes, Files.readAllBytes(file));
    }

    @Test
    void anUploadIsTheOwnersAlone() throws IOException, InterruptedException {
        org.junit.jupiter.api.Assumptions.assumeTrue(folder.getFileSystem().supportedFileAttributeViews().contains("posix"), "modes are POSIX's");
        String id = JSON.readTree(upload("w1", "cookies.txt", "x".getBytes(StandardCharsets.UTF_8)).body()).path("value").asText();
        assertTrue(sendFile("w1", id).path("ok").asBoolean());
        Path file = sent();
        for (Path dir : List.of(app.unichat.Present.of(file.getParent()), folder)) {
            assertEquals("rwx------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(dir)), dir.toString());
        }
    }

    @Test
    void anUploadsNameCanNeverLeaveItsFolder() throws IOException, InterruptedException {
        for (String name : List.of("../../x", "a/b", "con.txt", "CON.txt", "Lpt1", "\u0007bell", "n".repeat(300) + ".jpg", "", "..", "a\\..\\b")) {
            String id = JSON.readTree(upload("w1", name, new byte[] {1}).body()).path("value").asText();
            assertTrue(sendFile("w1", id).path("ok").asBoolean(), name);
            Path file = sent();
            String kept = String.valueOf(file.getFileName());
            assertEquals(folder.toAbsolutePath().normalize(), app.unichat.Present.of(app.unichat.Present.of(file.getParent()).getParent()).toAbsolutePath().normalize(),
                    "in its own folder: " + name + " → " + file);
            assertFalse(kept.isEmpty() || kept.length() > 120, name + " → " + kept);
            assertTrue(kept.chars().allMatch(c -> c >= ' ' && c != '/' && c != '\\'), name + " → " + kept);
            assertFalse(kept.startsWith("."), name + " → " + kept);
            assertFalse(List.of("con.txt", "CON.txt", "Lpt1").contains(kept), "a name Windows keeps: " + kept);
        }
        assertTrue(Uploads.clean("n".repeat(300) + ".jpg").endsWith(".jpg"), "the kind of file stays");
    }

    @Test
    void anUploadPastTheLimitIsRefusedUnread() throws IOException, InterruptedException {
        server.close();
        server = WireServer.start(Map.of("chat", new WireServer.Role(ChatMessaging.class, chats)), 0,
                WireServer.Limits.DEFAULT.withUploadBytes(4), folder);
        HttpResponse<String> r = upload("w1", "big.bin", new byte[5]);
        assertEquals(413, r.statusCode());
        try (Stream<Path> left = Files.walk(folder)) {
            assertEquals(List.of(), left.filter(Files::isRegularFile).toList(), "nothing written");
        }
        assertEquals(200, upload("w1", "small.bin", new byte[4]).statusCode());
    }

    @Test
    void aWebWindowCantNameAPathOfItsOwn() throws IOException, InterruptedException {
        int before = chats.messages(CHAT).size();
        JsonNode answer = sendFile("w1", "/etc/hosts");
        assertFalse(answer.path("ok").asBoolean(), answer.toString());
        assertEquals(before, chats.messages(CHAT).size(), "nothing sent");
        String id = JSON.readTree(upload("w1", "a.txt", new byte[] {1}).body()).path("value").asText();
        assertFalse(sendFile("w2", id).path("ok").asBoolean(), "another window's upload");
    }

    /** A clock the test sets. */
    private record At(Instant now) {
        Clock clock() { return Clock.fixed(now, ZoneOffset.UTC); }
    }

    @Test
    void uploadsOlderThanADayGoWhenTheServerStarts() throws IOException {
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        Path old = Files.createDirectories(folder.resolve("old"));
        Files.write(old.resolve("a.bin"), new byte[] {1});
        Files.setLastModifiedTime(old, FileTime.from(now.minus(Duration.ofHours(25))));
        Path fresh = Files.createDirectories(folder.resolve("fresh"));
        Files.write(fresh.resolve("b.bin"), new byte[] {1});
        Files.setLastModifiedTime(fresh, FileTime.from(now.minus(Duration.ofHours(23))));
        Uploads.tidy(folder, new At(now).clock());
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(fresh.resolve("b.bin")));
    }

    /** One upload that can't go (a folder whose file is held) doesn't keep the old ones after it: each goes on its own. */
    @Test
    void anUploadThatCantGoKeepsNoneOfTheOthers() throws IOException {
        org.junit.jupiter.api.Assumptions.assumeTrue(folder.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Instant now = Instant.parse("2026-12-21T12:00:00Z");
        Path held = Files.createDirectories(folder.resolve("held"));
        Files.write(held.resolve("a.bin"), new byte[] {1});
        java.util.List<Path> old = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Path o = Files.createDirectories(folder.resolve("old-" + i));
            Files.write(o.resolve("b.bin"), new byte[] {1});
            Files.setLastModifiedTime(o, FileTime.from(now.minus(Duration.ofDays(2))));
            old.add(o);
        }
        Files.setPosixFilePermissions(held, java.nio.file.attribute.PosixFilePermissions.fromString("r-x------"));
        Files.setLastModifiedTime(held, FileTime.from(now.minus(Duration.ofDays(2))));
        try {
            Uploads.tidy(folder, new At(now).clock());
            for (Path o : old) assertFalse(Files.exists(o), o + ": the one that can't go is listed first or last, whichever");
            assertTrue(Files.exists(held.resolve("a.bin")));
        } finally {
            Files.setPosixFilePermissions(held, java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"));
        }
    }
}
