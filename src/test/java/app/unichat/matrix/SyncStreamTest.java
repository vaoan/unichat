package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.wire.WireJson;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A whole /sync is read from disk a room at a time and written to it as it streams (2026-12-22: a tree of the
 * person's 85 MB snapshot ran the core out of memory twice in a row). Either way it gives exactly what the tree gave.
 */
class SyncStreamTest {
    private static final ObjectMapper MODEL = WireJson.mapper();
    /** Odd shapes a stranger's server could send: each read as the tree reads it. */
    private static final String[] ODD = {
        "", "[]", "{}", "{\"rooms\":[]}", "{\"rooms\":{\"join\":[],\"invite\":{\"!a:s\":null}}}",
        "{\"next_batch\":5,\"account_data\":{\"events\":{\"a\":{\"type\":\"m.direct\",\"content\":{\"@b:s\":[\"!a:s\"]}}}}}",
        "{\"rooms\":{\"join\":{\"!a:s\":\"x\",\"!b:s\":{\"timeline\":7}},\"leave\":{\"!a:s\":{}}},\"next_batch\":{\"x\":1}}",
        "{\"next_batch\":null,\"rooms\":{\"other\":{\"!a:s\":{}},\"join\":{\"!a:s\":{\"state\":{\"events\":[1,\"x\",{}]}}}}}",
    };

    @TempDir Path dir;
    private @Nullable HttpServer server;

    @AfterEach
    void stopServer() {
        if (server != null) server.stop(0);
    }

    // ---------------------------------------------------------------- reading

    @Test
    void aSnapshotReadARoomAtATimeBuildsTheSameModelAsItsTree() throws Exception {
        SyncFixture first = SyncFixture.small();
        SyncFixture second = first.next(); // rooms left, rooms joined, on top of the first
        SyncProcessor tree = new SyncProcessor(SyncFixture.ME);
        SyncProcessor streamed = new SyncProcessor(SyncFixture.ME);

        JsonNode firstTree = MatrixClient.JSON.readTree(first.json());
        try (SyncFile file = SyncFile.open(first.write(dir.resolve("first.json")))) {
            assertEquals(firstTree.path("next_batch").asText(null), file.nextBatch());
            assertEquals(dump(tree.replay(firstTree)), dump(streamed.replay(file)), "the same Result");
        }
        assertEquals(model(tree), model(streamed));
        assertTrue(tree.rooms().size() > 20, "something to compare");

        try (SyncFile file = SyncFile.open(second.write(dir.resolve("second.json")))) {
            assertEquals(dump(tree.process(MatrixClient.JSON.readTree(second.json()), true)), dump(streamed.process(file, true)));
        }
        assertEquals(model(tree), model(streamed));
        assertNull(tree.room(SyncFixture.roomId(0)), "a left room went");
    }

    @Test
    void oddShapesAndTheRedactionFixtureReadAsTheirTreesDo() throws Exception {
        String[] all = Arrays.copyOf(ODD, ODD.length + 1);
        all[ODD.length] = SyncCacheRedactionTest.SYNC;
        for (String json : all) {
            SyncProcessor tree = new SyncProcessor(SyncFixture.ME);
            SyncProcessor streamed = new SyncProcessor(SyncFixture.ME);
            JsonNode t = MatrixClient.JSON.readTree(json);
            Path f = Files.writeString(dir.resolve("odd.json"), json);
            try (SyncFile file = SyncFile.open(f)) {
                assertEquals(t.path("next_batch").asText(null), file.nextBatch(), json);
                assertEquals(dump(tree.replay(t)), dump(streamed.replay(file)), json);
            }
            assertEquals(model(tree), model(streamed), json);
        }
    }

    @Test
    void aCutSnapshotIsRefusedBeforeAnythingIsShown() throws Exception {
        String json = SyncFixture.small().json();
        Path f = Files.writeString(dir.resolve("cut.json"), json.substring(0, json.length() * 2 / 3));
        assertThrows(IOException.class, () -> SyncFile.open(f));
    }

    @Test
    void aDownloadIsDeletedOnceTakenIn() throws Exception {
        Path f = SyncFixture.small().write(dir.resolve("download.json"));
        try (SyncFile file = SyncFile.download(f, java.util.Map.of())) {
            new SyncProcessor(SyncFixture.ME).process(file, false);
            assertTrue(Files.exists(f));
        }
        assertFalse(Files.exists(f));
    }

    // ---------------------------------------------------------------- writing

    @Test
    void theStreamedRedactionWritesWhatTheTreeDid() throws Exception {
        SyncProcessor proc = new SyncProcessor(SyncFixture.ME);
        JsonNode in = MatrixClient.JSON.readTree(SyncFixture.small().json());
        proc.replay(in);
        Set<String> bots = new HashSet<>();
        for (MatrixRoom r : proc.rooms()) if (r.chat.bridgeBot()) bots.add(r.id);
        assertTrue(bots.contains(SyncFixture.roomId(3)), bots.toString());

        JsonNode streamed = SyncCacheRedactionTest.redact(in, bots);
        assertEquals(TreeRedaction.redact(in, bots), streamed);
        assertFalse(streamed.path("rooms").path("join").path(SyncFixture.roomId(3)).toString().contains("SECRETVALUE"),
                "no bot chat's message reaches the disk");
        for (String json : ODD) {
            JsonNode odd = MatrixClient.JSON.readTree(json);
            Set<String> some = Set.of("!a:s", "!b:s");
            assertEquals(TreeRedaction.redact(odd, some), json.isEmpty() ? odd : SyncCacheRedactionTest.redact(odd, some), json);
        }
    }

    @Test
    void aRefreshCutOffMidWayKeepsTheSnapshotThereWas() throws Exception {
        SyncCache cache = cache("cut");
        byte[] before = snapshot(cache);
        byte[] whole = SyncFixture.small().next().json().getBytes(StandardCharsets.UTF_8);

        // The stream itself fails part way (the network gone)…
        InputStream failing = new java.io.FilterInputStream(new ByteArrayInputStream(whole, 0, whole.length / 2)) {
            @Override public int read(byte[] b, int off, int len) throws IOException {
                int n = super.read(b, off, len);
                if (n < 0) throw new IOException("connection reset");
                return n;
            }
        };
        assertThrows(IOException.class, () -> cache.save(failing));
        stillThere(cache, before);
        // …or it just ends early: half a JSON.
        assertThrows(IOException.class, () -> cache.save(new ByteArrayInputStream(whole, 0, whole.length / 2)));
        stillThere(cache, before);
    }

    @Test
    void aRefreshOverTheNetworkCutOffMidWayKeepsTheSnapshotThereWas() throws Exception {
        SyncCache cache = cache("net");
        byte[] before = snapshot(cache);
        byte[] whole = SyncFixture.small().next().json().getBytes(StandardCharsets.UTF_8);
        serve(200, whole, whole.length / 2); // says the whole length, sends half and hangs up
        MatrixClient client = new MatrixClient(url(), "token");
        assertThrows(IOException.class, () -> client.stream(MatrixClient.CLIENT + "/sync", Duration.ofMinutes(1), cache::save));
        stillThere(cache, before);
    }

    @Test
    void aRefusedRefreshSaysWhyAndKeepsTheSnapshot() throws Exception {
        SyncCache cache = cache("refused");
        byte[] before = snapshot(cache);
        byte[] refusal = "{\"errcode\":\"M_UNKNOWN_TOKEN\",\"error\":\"no\"}".getBytes(StandardCharsets.UTF_8);
        serve(401, refusal, refusal.length);
        MatrixClient client = new MatrixClient(url(), "token");
        MatrixException e = assertThrows(MatrixException.class,
                () -> client.stream(MatrixClient.CLIENT + "/sync", Duration.ofMinutes(1), cache::save));
        assertEquals("M_UNKNOWN_TOKEN", e.errcode());
        stillThere(cache, before);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aWholeRefreshBecomesTheSnapshotWithBotChatsBlanked(boolean downloaded) throws Exception {
        SyncCache cache = cache("whole" + downloaded);
        SyncProcessor proc = processorOf(cache);
        SyncFixture fixture = SyncFixture.small();
        byte[] whole = fixture.json().getBytes(StandardCharsets.UTF_8);
        proc.replay(MatrixClient.JSON.readTree(whole)); // the bot chats are known
        serve(200, whole, whole.length);
        MatrixClient client = new MatrixClient(url(), "token");
        if (downloaded) {
            try (SyncFile file = cache.download(client, MatrixClient.CLIENT + "/sync", Duration.ofMinutes(1))) {
                assertEquals("s1", file.nextBatch());
                cache.keepDownload();
            }
            assertFalse(Files.exists(cache.download()), "the download goes once taken in");
        } else {
            client.stream(MatrixClient.CLIENT + "/sync", Duration.ofMinutes(1), cache::save);
        }
        String saved = Files.readString(cache.file());
        assertFalse(MatrixClient.JSON.readTree(saved).path("rooms").path("join").path(SyncFixture.roomId(3)).toString().contains("SECRETVALUE"),
                "no bot chat's message reaches the disk");
        assertTrue(saved.contains("SECRETVALUE"), "what isn't a bot chat stays (an invite from a bot isn't one yet)");
        assertTrue(saved.contains("hello 1.0"));
        assertFalse(Files.exists(cache.file().resolveSibling(cache.file().getFileName() + ".tmp")));
    }

    // ---------------------------------------------------------------- helpers

    private final java.util.Map<SyncCache, SyncProcessor> processors = new java.util.HashMap<>();

    private SyncCache cache(String key) {
        SyncProcessor proc = new SyncProcessor(SyncFixture.ME);
        SyncCache cache = new SyncCache(proc, "s", SyncFixture.ME, "stream-" + key);
        processors.put(cache, proc);
        return cache;
    }

    private SyncProcessor processorOf(SyncCache cache) { return Present.of(processors.get(cache)); }

    /** A snapshot saved before, as a refresh finds it. */
    private static byte[] snapshot(SyncCache cache) throws IOException {
        cache.save(new ByteArrayInputStream(SyncFixture.small().json().getBytes(StandardCharsets.UTF_8)));
        return Files.readAllBytes(cache.file());
    }

    private static void stillThere(SyncCache cache, byte[] before) throws IOException {
        assertArrayEquals(before, Files.readAllBytes(cache.file()), "the snapshot there was");
        try (SyncFile file = SyncFile.open(cache.file())) {
            assertEquals("s1", file.nextBatch(), "and it still reads");
        }
        assertFalse(Files.exists(cache.file().resolveSibling(cache.file().getFileName() + ".tmp")), "no half file left");
    }

    private void serve(int status, byte[] body, int sent) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server = s;
        s.createContext("/", ex -> {
            ex.sendResponseHeaders(status, body.length);
            OutputStream out = ex.getResponseBody();
            out.write(body, 0, sent);
            out.flush();
            if (sent == body.length) out.close();
            else ex.close(); // hangs up mid-way
        });
        s.start();
    }

    private String url() { return "http://127.0.0.1:" + Present.of(server).getAddress().getPort(); }

    /** Everything the processor holds of each room, but when an invite was first seen (now, each run). */
    private static JsonNode model(SyncProcessor proc) {
        ObjectNode out = MatrixClient.JSON.createObjectNode();
        for (MatrixRoom r : proc.rooms()) {
            ObjectNode room = MODEL.valueToTree(r);
            room.remove("invitedAt");
            if (r.invite) ((ObjectNode) room.path("chat")).remove("lastActivity"); // its invitedAt
            out.set(r.id, room);
        }
        out.set("m.direct", proc.directContentCopy());
        return out;
    }

    private static JsonNode dump(SyncProcessor.Result r) { return MODEL.valueToTree(r); }
}
