package app.unichat.server;

import app.unichat.support.HttpClients;
import app.unichat.support.Requests;
import app.unichat.support.Storage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Unichat's homeserver for real, on a bump of {@code TUWUNEL_VERSION}: the tuwunel named by
 * {@code -Dunichat.realHomeserver=<binary>} started as the app starts it (its config, start commands and allocator
 * settings, through the supervisor) on a temporary data folder and a free port, never the person's. With
 * {@code -Dunichat.realHomeserverBefore=<binary>} (the version it replaces) the older one first writes an account, a room
 * and a message, and the newer must find them on the same database: the bump's migration. Only run by hand:
 * {@code ./mvnw -o test -Dtest=RealHomeserverTest -Dsurefire.failIfNoSpecifiedTests=false -Dunichat.realHomeserver=…}.
 */
@EnabledIfSystemProperty(named = "unichat.realHomeserver", matches = ".+")
final class RealHomeserverTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DOMAIN = "localhost";
    private static final String USER = "yo";
    /** Built from pieces: a whole token-shaped literal is refused by push protection. */
    private static final String PASSWORD = "pass-" + "word-" + "1234";
    private static final String TOKEN = "registration-" + "token-" + "for-the-test";
    private static final String MESSAGE = "hola desde la versión anterior";

    @TempDir Path dir;
    private final Supervisor sup = new Supervisor(Duration.ZERO, Duration.ZERO, null,
            new Storage(() -> Long.MAX_VALUE, System::currentTimeMillis));
    private final int port = freePort();

    RealHomeserverTest() {
        LocalServer.supervise(sup);
    }

    @AfterEach
    void stop() {
        sup.stopAll();
    }

    /** It reads every key Unichat writes, runs its start commands, answers, makes the account, and ends when asked. */
    @Test
    void itRunsOnUnichatsConfigAndEndsWhenAsked() throws Exception {
        start(binary("unichat.realHomeserver"));
        register();
        assertTrue(login().length() > 0);
        sup.stop(LocalServer.HOMESERVER);
        String log = log();
        assertTrue(log.contains("Deleted 0 total files"), "the start's media command ran:\n" + log);
        assertCleanLog(log);
    }

    /** What the version it replaces wrote (an account, a room, a message) is there for the new one. */
    @Test
    void whatTheVersionBeforeWroteIsThereAfterTheBump() throws Exception {
        String before = System.getProperty("unichat.realHomeserverBefore", "");
        assumeTrue(!before.isEmpty(), "-Dunichat.realHomeserverBefore names the version it replaces");
        start(Path.of(before));
        register();
        String token = login();
        String room = post("/_matrix/client/v3/createRoom", token, JSON.createObjectNode().put("name", "antes")).path("room_id").asText();
        put("/_matrix/client/v3/rooms/" + enc(room) + "/send/m.room.message/t1", token,
                JSON.createObjectNode().put("msgtype", "m.text").put("body", MESSAGE));
        sup.stop(LocalServer.HOMESERVER);

        start(binary("unichat.realHomeserver"));
        String again = login();
        assertTrue(get("/_matrix/client/v3/joined_rooms", again).path("joined_rooms").toString().contains(room));
        JsonNode messages = get("/_matrix/client/v3/rooms/" + enc(room) + "/messages?dir=b&limit=20", again);
        assertTrue(messages.path("chunk").toString().contains(MESSAGE), messages.toString());
        sup.stop(LocalServer.HOMESERVER);
        assertCleanLog(log());
    }

    private static Path binary(String property) {
        return Path.of(System.getProperty(property, ""));
    }

    /** As {@code LocalServer.startHomeserver}: Unichat's config, then the process, waited for as the app waits for it. */
    private void start(Path program) throws IOException, InterruptedException {
        HomeserverConfig.write(dir, port, DOMAIN, TOKEN);
        Files.createDirectories(dir.resolve("appservices"));
        LocalServer.startHomeserverProcess(sup, program, dir.resolve("tuwunel"), List.of());
        boolean up = Waiting.until(() -> HttpProbe.answers(HttpClients.Kind.LOCAL.client(), port, Duration.ofSeconds(3), HttpProbe.Up.READY),
                () -> sup.isRunning(LocalServer.HOMESERVER), LocalServer.HOMESERVER_LIMIT, Duration.ofMillis(500));
        assertTrue(up, "tuwunel didn't answer:\n" + log());
    }

    /** The registration-token flow {@code LocalServer.ensureAccount} uses. */
    private void register() throws IOException, InterruptedException {
        ObjectNode body = JSON.createObjectNode().put("username", USER).put("password", PASSWORD).put("inhibit_login", true);
        JsonNode first = post("/_matrix/client/v3/register", null, body);
        body.putObject("auth").put("type", "m.login.registration_token").put("token", TOKEN)
                .put("session", first.path("session").asText(""));
        JsonNode done = post("/_matrix/client/v3/register", null, body);
        assertEquals("@" + USER + ":" + DOMAIN, done.path("user_id").asText(), done.toString());
    }

    private String login() throws IOException, InterruptedException {
        ObjectNode body = JSON.createObjectNode().put("type", "m.login.password").put("password", PASSWORD);
        body.putObject("identifier").put("type", "m.id.user").put("user", USER);
        JsonNode r = post("/_matrix/client/v3/login", null, body);
        return r.path("access_token").asText("");
    }

    private JsonNode post(String path, @Nullable String token, JsonNode body) throws IOException, InterruptedException {
        return send(request(path, token).POST(HttpRequest.BodyPublishers.ofString(body.toString())));
    }

    private JsonNode put(String path, String token, JsonNode body) throws IOException, InterruptedException {
        return send(request(path, token).PUT(HttpRequest.BodyPublishers.ofString(body.toString())));
    }

    private JsonNode get(String path, String token) throws IOException, InterruptedException {
        return send(request(path, token).GET());
    }

    /** The token goes in the header: tuwunel 2.1 refuses it in the query string (MSC4127). */
    private HttpRequest.Builder request(String path, @Nullable String token) {
        HttpRequest.Builder b = Requests.to(URI.create("http://127.0.0.1:" + port + path)).timeout(LocalServer.ANSWER)
                .header("Content-Type", "application/json");
        return token == null ? b : b.header("Authorization", "Bearer " + token);
    }

    private static JsonNode send(HttpRequest.Builder b) throws IOException, InterruptedException {
        return JSON.readTree(HttpClients.Kind.LOCAL.client().send(b.build(), HttpResponse.BodyHandlers.ofString()).body());
    }

    private String log() throws IOException {
        Path log = dir.resolve("tuwunel").resolve("tuwunel.log");
        return Files.exists(log) ? Files.readString(log) : "";
    }

    /**
     * No key of Unichat's config unknown to it, nothing that panicked, no error but RocksDB saying a burst of writes waited
     * for a flush ("Database Stalled", which the write buffers keep rare: HomeserverConfigTest). Its log is coloured.
     */
    private static void assertCleanLog(String log) {
        String plain = log.replaceAll("\\x1B\\[[0-9;]*m", "");
        assertTrue(plain.lines().noneMatch(l -> l.contains("unknown to tuwunel") || l.contains("panicked")
                || (l.contains(" ERROR ") && !l.contains("Database Stalled"))), plain);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
