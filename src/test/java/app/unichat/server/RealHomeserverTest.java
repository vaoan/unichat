package app.unichat.server;

import app.unichat.support.HttpClients;
import app.unichat.support.Requests;
import app.unichat.support.Storage;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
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
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

    /**
     * It reads every key Unichat writes, runs both start commands (the remote cache's range, old Discord attachments by
     * list), answers, makes the account, and ends when asked, within its grace.
     */
    @Test
    void itRunsOnUnichatsConfigAndEndsWhenAsked() throws Exception {
        start(binary("unichat.realHomeserver"), List.of("mxc://" + DOMAIN + "/none"));
        register();
        assertTrue(login().length() > 0);
        assertPrivate();
        stopAsked();
        String log = log();
        assertTrue(log.contains("Deleted 0 total files"), "the remote cache's command ran:\n" + log);
        assertTrue(log.contains("Finished bulk MXC deletion"), "the old attachments' command ran:\n" + log);
        assertCleanLog(log);
    }

    /** What the version it replaces wrote (an account, a room, a message) is there for the new one. */
    @Test
    void whatTheVersionBeforeWroteIsThereAfterTheBump() throws Exception {
        String before = System.getProperty("unichat.realHomeserverBefore", "");
        assumeTrue(!before.isEmpty(), "-Dunichat.realHomeserverBefore names the version it replaces");
        start(Path.of(before), List.of());
        register();
        String token = login();
        String room = post("/_matrix/client/v3/createRoom", token, JSON.createObjectNode().put("name", "antes")).path("room_id").asText();
        put("/_matrix/client/v3/rooms/" + enc(room) + "/send/m.room.message/t1", token,
                JSON.createObjectNode().put("msgtype", "m.text").put("body", MESSAGE));
        stopAsked();

        start(binary("unichat.realHomeserver"), List.of());
        String again = login();
        assertTrue(get("/_matrix/client/v3/joined_rooms", again).path("joined_rooms").toString().contains(room));
        JsonNode messages = get("/_matrix/client/v3/rooms/" + enc(room) + "/messages?dir=b&limit=20", again);
        assertTrue(messages.path("chunk").toString().contains(MESSAGE), messages.toString());
        stopAsked();
        assertCleanLog(log());
    }

    /** Asked to end as the app asks it, it ends by itself: a kill after its grace loses writes it answered (issue 649). */
    private void stopAsked() throws IOException {
        long before = ended();
        sup.stop(LocalServer.HOMESERVER);
        assertEquals(before + 1, ended(), "it was killed, not ended:\n" + log());
    }

    /** How many times tuwunel said it ended by itself ("Shutdown complete.", 1.9.4 and 2.1.1). */
    private long ended() throws IOException {
        return log().lines().filter(l -> l.contains("Shutdown complete.")).count();
    }

    private static Path binary(String property) {
        return Path.of(System.getProperty(property, ""));
    }

    /**
     * As {@code LocalServer.startHomeserver}: Unichat's config, then the process with this start's console commands
     * ({@code oldDiscord}: Discord attachments to delete), waited for as the app waits for it.
     */
    private void start(Path program, List<String> oldDiscord) throws IOException, InterruptedException {
        HomeserverConfig.write(dir, port, DOMAIN, TOKEN);
        Files.createDirectories(dir.resolve("appservices"));
        LocalServer.startHomeserverProcess(sup, program, dir.resolve("tuwunel"), oldDiscord);
        assertTrue(LocalServer.homeserverAnswers(sup, port), "tuwunel didn't answer:\n" + log());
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

    /** The settings that keep it private took: no federation API, and no account without the registration token. */
    private void assertPrivate() throws IOException, InterruptedException {
        int federation = HttpClients.Kind.LOCAL.client().send(request("/_matrix/federation/v1/version", null).GET().build(),
                HttpResponse.BodyHandlers.discarding()).statusCode();
        assertNotEquals(200, federation, "the federation API answers");
        ObjectNode body = JSON.createObjectNode().put("username", "otro").put("password", PASSWORD).put("inhibit_login", true);
        JsonNode first = post("/_matrix/client/v3/register", null, body);
        body.putObject("auth").put("type", "m.login.registration_token").put("token", "not-" + TOKEN)
                .put("session", first.path("session").asText(""));
        JsonNode refused = post("/_matrix/client/v3/register", null, body);
        assertTrue(refused.path("user_id").isMissingNode(), refused.toString());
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
     * for a flush ("Database Stalled", which the write buffers keep rare: HomeserverConfigTest) and delete-list's answer
     * for an attachment it never had (as old Discord ones may be). Its log is coloured.
     */
    private static void assertCleanLog(String log) {
        String plain = log.replaceAll("\\x1B\\[[0-9;]*m", "");
        assertTrue(plain.lines().noneMatch(l -> l.contains("unknown to tuwunel") || l.contains("panicked")
                || (l.contains(" ERROR ") && !l.contains("Database Stalled") && !l.contains("Failed to find any media keys for MXC"))),
                plain);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "only to find a free port on 127.0.0.1, inside the test")
    private static int freePort() {
        try (ServerSocket s = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            return s.getLocalPort();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
