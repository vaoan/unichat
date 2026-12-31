package app.unichat.service;

import app.unichat.model.Chat;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * The chats the person deleted or left in Unichat ("Delete chat", "Leave group"), as the cloud carries them to their
 * other computers, only sealed in the vault: one entry per chat's key ({@link ChatKeys}), {@code {"at"}} (when, in ms).
 * Each computer has its own server, so another computer leaves and forgets its own room of that chat, through the same
 * {@code leaveHere} the person's did, once the chat is there: never anything more on the network than the person did.
 * The rule for a chat that came back (networks bring a deleted chat back with its next message): a chat whose latest
 * message is newer than the deletion is alive again there, and stays. Kept in {@link #FILE}: this computer's own
 * deletions and those it settled (left here, or found alive again); one whose chat isn't here yet isn't settled, so each
 * round offers it again until the chat comes. A key two chats share here (one chat's rooms of two accounts) is never
 * kept nor acted on: which one is meant can't be told. Nothing is said before the chats are in ({@link SyncedChats}).
 */
public final class LeftChats {
    /** Where this computer keeps them, in its data folder. */
    public static final String FILE = "left-chats.json";
    /** How far ahead of this computer's clock a deletion may be: further, it would win over every message to come. */
    static final Duration AHEAD = Duration.ofDays(1);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String AT = "at";

    private final ChatService svc;
    private final SyncedChats chats;
    private final KeptFile file;
    private final Function<String, CompletableFuture<Void>> leaveHere;
    /** Each chat's key → its deletion, settled here; guarded by this. */
    private final Map<String, ObjectNode> settled = new TreeMap<>();
    /** How many changes were made: each write's version ({@link KeptFile}). Guarded by this. */
    private long changes;

    /** @param leaveHere leaves and forgets a chat on this computer's server (by its id), never telling the other computers */
    public LeftChats(ChatService svc, Path file, Function<String, CompletableFuture<Void>> leaveHere) {
        this.svc = svc;
        this.chats = new SyncedChats(svc);
        this.file = new KeptFile(file, "Chats deleted");
        this.leaveHere = leaveHere;
        read(file);
    }

    /**
     * The person's: {@code chatId} left and forgotten here, then kept by its key for their other computers; never a
     * space, nor a key another chat here shares (theirs might be the other one).
     */
    public CompletableFuture<Void> leave(String chatId) {
        Chat c = svc.chat(chatId);
        Map<String, Chat> unique = chats.uniqueByKey();
        String key = c == null || c.space() || unique == null || !unique.containsKey(c.prefKey()) ? null : c.prefKey();
        return leaveHere.apply(chatId).thenRun(() -> {
            if (key != null) settle(Map.of(key, deletion(Instant.now())), Set.of());
        });
    }

    /** Each chat deleted here or settled, by key; null until the chats are in. */
    public @Nullable Map<String, JsonNode> here() {
        if (chats.byKey() == null) return null;
        synchronized (this) {
            return new TreeMap<>(settled);
        }
    }

    /** Whether {@code key}'s deletion is settled here: one that isn't (its chat not here yet) says nothing of it. */
    public synchronized boolean knows(String key) {
        return settled.containsKey(key);
    }

    /**
     * Another computer's deletions, each settled once its chat is here (left, or alive again) or when it's deleted here
     * too (the merge's time kept); a key two chats here share is never acted on. Whether any chat was left.
     */
    public boolean adopt(Map<String, @Nullable JsonNode> changed) {
        Map<String, Chat> unique = chats.uniqueByKey();
        if (unique == null) return false;
        Instant latest = Instant.now().plus(AHEAD);
        Map<String, ObjectNode> settling = new TreeMap<>();
        List<String> leaving = new ArrayList<>();
        Set<String> gone = new TreeSet<>();
        for (var e : changed.entrySet()) {
            JsonNode v = e.getValue();
            if (v == null) {
                gone.add(e.getKey());
                continue;
            }
            if (!v.path(AT).isIntegralNumber()) continue; // not a deletion of ours
            Instant at = Instant.ofEpochMilli(v.path(AT).asLong());
            if (at.isAfter(latest)) continue; // far ahead: it would win over every message to come
            Chat c = unique.get(e.getKey());
            if (c == null) {
                if (knows(e.getKey())) settling.put(e.getKey(), deletion(at)); // deleted here too: the merge's time
                continue; // else its chat isn't here (yet): waits
            }
            settling.put(e.getKey(), deletion(at));
            if (!c.lastActivity().isAfter(at)) leaving.add(c.id()); // a newer message: alive again, it stays
        }
        settle(settling, gone);
        for (String id : leaving) {
            var _ = leaveHere.apply(id).exceptionally(err -> {
                System.err.println("A chat deleted on another computer wasn't left here; left as it is: " + err.getClass().getSimpleName());
                return null;
            });
        }
        return !leaving.isEmpty();
    }

    /** Kept as settled before any is left, so a round meanwhile never leaves one twice; written once, outside the lock. */
    private void settle(Map<String, ObjectNode> settling, Set<String> gone) {
        byte[] bytes;
        long version;
        synchronized (this) {
            boolean changed = settled.keySet().removeAll(gone);
            for (var e : settling.entrySet()) changed |= !e.getValue().equals(settled.put(e.getKey(), e.getValue()));
            if (!changed) return;
            bytes = bytes();
            version = ++changes;
        }
        file.write(bytes, version);
    }

    private static ObjectNode deletion(Instant at) {
        return JSON.createObjectNode().put(AT, at.toEpochMilli());
    }

    private void read(Path from) {
        if (!Files.isRegularFile(from)) return;
        try {
            JSON.readTree(from.toFile()).path("left").properties().forEach(e -> {
                if (e.getValue().path(AT).isIntegralNumber()) settled.put(e.getKey(), deletion(Instant.ofEpochMilli(e.getValue().path(AT).asLong())));
            });
        } catch (IOException | RuntimeException e) {
            System.err.println("Chats deleted: " + from.getFileName() + " not read: " + e.getClass().getSimpleName());
        }
    }

    /** What the file holds now. Caller holds this. */
    private byte[] bytes() {
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        n.putObject("left").setAll(settled);
        try {
            return JSON.writeValueAsBytes(n);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
