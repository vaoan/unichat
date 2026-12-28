package app.unichat.matrix;

import app.unichat.settings.Settings;
import app.unichat.support.Hashes;
import app.unichat.support.PathParts;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonToken;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;


/** The last full /sync on disk, shown instantly on the next start. Bot chats' messages never reach it ({@link #redact}).
 * Never whole in memory, written or read: a whole account's sync is tens of MB, a tree of it hundreds. */
final class SyncCache {
    private final SyncProcessor proc;
    private final String serverName;
    private final String userId;
    private final String sessionKey;

    SyncCache(SyncProcessor proc, String serverName, String userId, String sessionKey) {
        this.proc = proc;
        this.serverName = serverName;
        this.userId = userId;
        this.sessionKey = sessionKey;
    }

    /** Last full /sync response for this account; shown instantly on the next start (like Element's cache). */
    Path file() {
        // Per session, not only per user: two servers can share the name and user (Docker and the local server are
        // both "localhost" / @yo:localhost), and a new session must never show another one's chats.
        return Settings.get().cacheDir().resolve("sync-" + Hashes.sha256(serverName + "|" + userId).substring(0, 16) + "-" + sessionKey + ".json");
    }

    /** Removes every session's cached sync (called on sign-in: the new session builds its own). */
    static void drop() {
        try (var files = Files.list(Settings.get().cacheDir())) {
            for (Path f : files.filter(x -> PathParts.name(x).matches("sync-.*\\.json(\\.whole)?(\\.tmp)?")).toList()) Files.deleteIfExists(f);
        } catch (IOException ignored) {
            // No cache dir yet.
        }
    }

    /**
     * Shows the snapshot: replayed into the model a room at a time ({@link SyncFile}; a tree of the whole file ran the
     * core out of memory, 2026-12-22, 85 MB of JSON), then {@code shown} has its token and what changed. False when
     * there's none to go on from. A download left by a run cut short goes first: it holds bot chats' messages.
     */
    boolean replay(BiConsumer<String, SyncProcessor.Result> shown) {
        dropDownload();
        Path f = file();
        if (!Files.exists(f)) return false;
        try (SyncFile snapshot = SyncFile.open(f)) {
            String token = snapshot.nextBatch();
            if (token == null) return false;
            SyncProcessor.Result r;
            synchronized (proc) {
                r = proc.replay(snapshot);
            }
            shown.accept(token, r);
            return true;
        } catch (Exception e) {
            System.err.println("Ignoring unreadable sync cache: " + e);
            return false;
        }
    }

    /** Replaces the snapshot with a fresh whole sync as it arrives: never a tree nor bytes of it whole. */
    void refresh(MatrixClient client, String path) throws IOException {
        client.stream(path, Duration.ofMinutes(5), this::save);
    }

    /** Where a whole /sync is downloaded before it's taken in ({@link #download}): this session's, and never left behind. */
    Path download() { return file().resolveSibling(PathParts.name(file()) + ".whole"); }

    /**
     * Downloads a whole /sync to disk as it arrives, never whole in memory: the next step reads it a room at a time
     * ({@link SyncFile}), then {@link #keepDownload} makes it the snapshot. Bot chats are blanked as it's written (those the
     * model knows, and any with a bot chat's shape); still the owner's only, deleted once taken in, and a leftover of a run
     * cut short goes at the next start ({@link #dropDownload}).
     */
    SyncFile download(MatrixClient client, String path, Duration timeout) throws IOException {
        Path whole = download();
        Set<String> known = botRoomIds();
        // Blanked as it's written: the model may know no chat yet (the account's first sync), so a room it doesn't know
        // is looked at as it came (BotChatShape), one room at a time. The model still takes the bot chats in as they came
        // (a bridge says it's signed in there): those few rooms stay in memory, never on disk.
        Map<String, byte[]> asTheyCame = new HashMap<>();
        client.stream(path, timeout, body -> SafeFile.at(whole).ownerOnly().write(out -> {
            try (JsonParser in = MatrixClient.JSON.createParser(body);
                 JsonGenerator gen = MatrixClient.JSON.createGenerator(out)) {
                redact(in, gen, known, userId, asTheyCame);
            }
        }));
        return SyncFile.download(whole, asTheyCame);
    }

    /** A whole /sync downloaded and taken in becomes the snapshot, with what the model now knows of bot chats. */
    void keepDownload() {
        try (InputStream in = Files.newInputStream(download())) {
            save(in);
        } catch (IOException e) {
            System.err.println("Could not save sync cache: " + e);
        }
    }

    /** The download and its half (a run killed while it arrived): both hold bot chats' messages as they came. */
    void dropDownload() {
        try {
            Files.deleteIfExists(SafeFile.at(download()).part());
            Files.deleteIfExists(download());
        } catch (IOException e) {
            System.err.println("Could not delete a sync download: " + e);
        }
    }

    /**
     * A whole /sync becomes the snapshot as it streams, bot chats blanked ({@link #redact}), never a tree nor bytes of
     * it whole. Written beside it and moved into place: a sync cut off mid-way keeps the snapshot there was.
     */
    void save(InputStream body) throws IOException {
        Set<String> botRoomIds = botRoomIds();
        SafeFile.at(file()).ownerOnly().write(out -> {
            try (JsonParser in = MatrixClient.JSON.createParser(body);
                 JsonGenerator gen = MatrixClient.JSON.createGenerator(out)) {
                redact(in, gen, botRoomIds);
            }
        });
    }

    /** The bot chats the model knows now. */
    private Set<String> botRoomIds() {
        Set<String> ids = new HashSet<>();
        synchronized (proc) {
            for (MatrixRoom r : proc.rooms()) if (r.chat.bridgeBot()) ids.add(r.id);
        }
        return ids;
    }

    static void redact(JsonParser in, JsonGenerator out, Set<String> botRoomIds) throws IOException {
        redact(in, out, botRoomIds, null, new HashMap<>());
    }

    /**
     * Copies a /sync from {@code in} to {@code out} with bridge-bot rooms' message content blanked, so login credentials
     * (cookies, tokens, QR data) sent in those DMs never reach the on-disk cache. Streamed: only a bot room is ever a
     * tree; everything else passes through token by token. With {@code me}, a room not in {@code botRoomIds} is read as a
     * tree too, and blanked when it has a bot chat's shape ({@link BotChatShape}): the model may not know it yet. Each room
     * blanked is put in {@code asTheyCame} as it came (its JSON), by {@link SyncFile#key}.
     */
    static void redact(JsonParser in, JsonGenerator out, Set<String> botRoomIds, @Nullable String me,
                       Map<String, byte[]> asTheyCame) throws IOException {
        if (in.nextToken() != JsonToken.START_OBJECT) {
            if (in.currentToken() != null) out.copyCurrentStructure(in);
            return;
        }
        out.writeStartObject();
        while (in.nextToken() == JsonToken.FIELD_NAME) {
            String name = in.currentName();
            out.writeFieldName(name);
            if (in.nextToken() == JsonToken.START_OBJECT && "rooms".equals(name)) rooms(in, out, botRoomIds, me, asTheyCame);
            else out.copyCurrentStructure(in);
        }
        out.writeEndObject();
    }

    /** Inside {@code rooms}: the bot rooms of each section blanked, the rest copied. */
    private static void rooms(JsonParser in, JsonGenerator out, Set<String> botRoomIds, @Nullable String me,
                              Map<String, byte[]> asTheyCame) throws IOException {
        out.writeStartObject();
        while (in.nextToken() == JsonToken.FIELD_NAME) {
            String section = in.currentName();
            out.writeFieldName(section);
            if (in.nextToken() != JsonToken.START_OBJECT || !SECTIONS.contains(section)) {
                out.copyCurrentStructure(in);
                continue;
            }
            out.writeStartObject();
            while (in.nextToken() == JsonToken.FIELD_NAME) {
                String id = in.currentName();
                out.writeFieldName(id);
                if (in.nextToken() != JsonToken.START_OBJECT || (me == null && !botRoomIds.contains(id))) {
                    out.copyCurrentStructure(in);
                    continue;
                }
                JsonNode room = in.readValueAsTree();
                if (botRoomIds.contains(id) || (me != null && BotChatShape.of(room, me))) {
                    // One bot chat's JSON, never the sync's (a tree of it is ~8 times it).
                    asTheyCame.put(SyncFile.key(section, id), MatrixClient.JSON.writeValueAsBytes(room)); // lesson-ok: whole-sync-tree
                    out.writeTree(blanked(room));
                } else {
                    out.writeTree(room);
                }
            }
            out.writeEndObject();
        }
        out.writeEndObject();
    }

    private static final Set<String> SECTIONS = Set.of("join", "invite", "leave");

    private static JsonNode blanked(JsonNode room) {
        blank(room.path("timeline").path("events"));
        blank(room.path("state").path("events"));
        blank(room.path("invite_state").path("events"));
        return room;
    }

    /** Blanks message-type events (no state_key); state events keep their content so the room still resolves. */
    private static void blank(JsonNode events) {
        if (!events.isArray()) return;
        for (JsonNode ev : events) {
            if (!(ev instanceof ObjectNode o)) continue;
            if (o.has("state_key")) continue;
            o.set("content", MatrixClient.JSON.createObjectNode());
        }
    }
}
