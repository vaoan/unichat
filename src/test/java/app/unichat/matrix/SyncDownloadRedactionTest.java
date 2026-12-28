package app.unichat.matrix;

import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The first whole sync of an account goes to disk as it arrives, before the model knows any of its chats: a bridge bot's
 * chat (the login's cookies, tokens and QR codes, typed or sent there) is blanked as it's written, never on disk as it came.
 */
class SyncDownloadRedactionTest {
    private @Nullable HttpServer server;
    private @Nullable SyncCache cache;

    @AfterEach
    void stop() throws IOException {
        if (server != null) server.stop(0);
        if (cache != null) cache.dropDownload();
    }

    private MatrixClient homeserverAnswering(byte[] sync) throws IOException {
        HttpServer made = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server = made;
        made.createContext("/", ex -> {
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, sync.length);
            try (OutputStream out = ex.getResponseBody()) {
                out.write(sync);
            }
        });
        made.start();
        return new MatrixClient("http://127.0.0.1:" + made.getAddress().getPort(), "tok");
    }

    @Test
    void aBotChatsMessagesNeverReachTheDiskAsTheyCameInTheFirstWholeSync() throws Exception {
        SyncFixture fixture = SyncFixture.small();
        assertTrue(fixture.json().contains("SECRETVALUE"), "the fake sync carries a bot chat's login");
        MatrixClient client = homeserverAnswering(fixture.json().getBytes(StandardCharsets.UTF_8));
        SyncProcessor proc = new SyncProcessor(SyncFixture.ME);
        SyncCache c = new SyncCache(proc, "s", SyncFixture.ME, "download"); // a model that knows no chat yet
        cache = c;
        try (SyncFile taken = c.download(client, "/_matrix/client/v3/sync", Duration.ofMinutes(1))) {
            String written = Files.readString(c.download());
            JsonNode rooms = MatrixClient.JSON.readTree(written).path("rooms");
            for (int i = 0; i < 24; i++) {
                if (SyncFixture.botRoom(i)) assertFalse(rooms.path("join").path(SyncFixture.roomId(i)).toString().contains("SECRETVALUE"),
                        "no bot chat's message as it came: " + i);
            }
            assertFalse(rooms.path("invite").path("!invbots1:s").toString().contains("SECRETVALUE"), "nor a bot's invite");
            assertTrue(rooms.path("invite").path("!invs1:s").toString().contains("SECRETVALUE"), "a person's invite as it came");
            assertTrue(written.contains("hello 1.0"), "everyone else's chats as they came");
            assertNotNull(taken.nextBatch(), "and it reads as a sync");
            proc.process(taken, false);
            // The model still reads the bot chat as it came: how a bridge says it's signed in ("Successfully logged in").
            assertTrue(app.unichat.Present.of(proc.room(SyncFixture.roomId(3))).timeline.stream()
                    .anyMatch(m -> m.body() != null && m.body().contains("SECRETVALUE")), "the model reads the bot chat as it came");
        }
    }
}
