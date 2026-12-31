package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.ConnectionState;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The chats deleted here, kept by key as the cloud carries them, and another computer's left here by its rule. */
class LeftChatsTest {
    @TempDir Path dir;
    private final List<String> left = new CopyOnWriteArrayList<>();

    /** The demo's chats, online. */
    private static final class Online extends MockChatService {
        volatile boolean online = true;

        @Override public ConnectionState connectionState() { return online ? ConnectionState.ONLINE : ConnectionState.CONNECTING; }
    }

    private final Online svc = new Online();

    private LeftChats chats() {
        return new LeftChats(svc, dir.resolve("left-chats.json"), id -> {
            left.add(id);
            return svc.leaveChat(id);
        });
    }

    private Chat aChat() {
        return svc.chats().stream().filter(c -> c.prefKey() != null && !c.space()).sorted(java.util.Comparator.comparing(Chat::id))
            .findFirst().orElseThrow();
    }

    private static JsonNode at(Instant when) {
        return JsonNodeFactory.instance.objectNode().put("at", when.toEpochMilli());
    }

    @Test
    void aChatDeletedHereIsKeptByItsKeyWithWhenThroughARestart() throws Exception {
        Chat c = aChat();
        String key = Objects.requireNonNull(c.prefKey());
        Instant before = Instant.now();
        chats().leave(c.id()).get();
        Map<String, JsonNode> here = Objects.requireNonNull(chats().here());
        assertEquals(java.util.Set.of(key), here.keySet());
        assertFalse(Instant.ofEpochMilli(app.unichat.Present.of(here.get(key)).path("at").asLong()).isBefore(before.minusMillis(1)));
        assertTrue(chats().knows(key));
        assertNull(svc.chat(c.id()));
    }

    @Test
    void aLeaveThatFailsKeepsNothing() {
        Chat c = aChat();
        LeftChats l = new LeftChats(svc, dir.resolve("left-chats.json"), id -> CompletableFuture.failedFuture(new IllegalStateException("no")));
        assertTrue(l.leave(c.id()).isCompletedExceptionally());
        assertEquals(Map.of(), l.here());
    }

    @Test
    void beforeTheChatsAreInNothingIsSaidNorLeft() {
        svc.online = false;
        Chat c = aChat();
        LeftChats l = chats();
        assertNull(l.here());
        assertFalse(l.adopt(one(Objects.requireNonNull(c.prefKey()), at(Instant.now()))));
        assertEquals(List.of(), left);
    }

    @Test
    void whatTheAccountSaysThatIsntADeletionOrIsFarAheadIsNeverTaken() {
        Chat c = aChat();
        LeftChats l = chats();
        Map<String, @Nullable JsonNode> came = new HashMap<>();
        String key = Objects.requireNonNull(c.prefKey());
        came.put(key, TextNode.valueOf("now"));
        assertFalse(l.adopt(came));
        came.put(key, JsonNodeFactory.instance.objectNode().put("at", "soon"));
        assertFalse(l.adopt(came));
        came.put(key, at(Instant.now().plus(java.time.Duration.ofDays(3)))); // it would win over every message to come
        assertFalse(l.adopt(came));
        assertEquals(List.of(), left);
        assertFalse(l.knows(key));
    }

    @Test
    void aDeletionLeavesOnlyAChatWhoseLatestMessageIsntNewer() {
        Chat c = aChat();
        String key = Objects.requireNonNull(c.prefKey());
        Instant deleted = Instant.now();
        c.setLastActivity(deleted.plusSeconds(1));
        LeftChats l = chats();
        assertFalse(l.adopt(one(key, at(deleted))), "alive again: left alone");
        assertTrue(l.knows(key), "settled: never asked again");
        assertEquals(List.of(), left);
        assertTrue(l.adopt(one(key, at(deleted.plusSeconds(5)))), "deleted again, after that message");
        assertEquals(List.of(c.id()), left);
    }

    private static Map<String, @Nullable JsonNode> one(String key, JsonNode value) {
        Map<String, @Nullable JsonNode> out = new HashMap<>();
        out.put(key, value);
        return out;
    }

    /**
     * A key two chats share here (two accounts of one network in the same group) can't say which the person deleted:
     * neither is kept as deleted, and one deleted elsewhere leaves neither.
     */
    @Test
    void aKeyTwoChatsShareIsNeverKeptNorLeft() throws Exception {
        Chat c = aChat();
        String key = Objects.requireNonNull(c.prefKey());
        Chat twin = new Chat("!twin:demo");
        twin.setPrefKey(key);
        svc.chats.put(twin.id(), twin);
        LeftChats l = chats();
        assertFalse(l.adopt(one(key, at(Instant.now()))), "which one? neither");
        assertEquals(List.of(), left);
        l.leave(c.id()).get();
        assertEquals(List.of(c.id()), left, "left here, as the person asked");
        assertEquals(Map.of(), l.here(), "but never kept for the other computers: theirs might be the other one");
    }
}
