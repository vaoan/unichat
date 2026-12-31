package app.unichat.service;

import app.unichat.service.BridgeAccess.DiscordGuild;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Discord servers chosen here, kept as the cloud carries them, and another computer's applied at this bridge. */
class SyncedServersTest {
    private static final String ACCOUNT = "discordgo:111111111111111111";
    private static final String GAMES = "123456789012345678";

    @TempDir Path dir;
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final AtomicInteger lists = new AtomicInteger();
    private volatile @Nullable String account = ACCOUNT;

    private SyncedServers servers() {
        return new SyncedServers(dir.resolve("discord-servers.json"), new SyncedServers.Bridge(() -> account, () -> {
            lists.incrementAndGet();
            return CompletableFuture.completedFuture(List.of(new DiscordGuild(GAMES, "Games", false)));
        }, (id, on) -> {
            asked.add(id + "=" + on);
            return CompletableFuture.completedFuture(answered);
        }));
    }

    /** Whether the bridge answers (done or refused) or says nothing in time. */
    private volatile boolean answered = true;

    private static ObjectNode choice(boolean on, String account) {
        return JsonNodeFactory.instance.objectNode().put("on", on).put("account", account);
    }

    @Test
    void aChoiceMadeHereIsKeptWithItsAccountThroughARestart() {
        servers().chosen(GAMES, true);
        assertEquals(Map.of(GAMES, choice(true, ACCOUNT)), servers().here());
    }

    @Test
    void whatTheAccountSaysThatIsntAChoiceIsNeverTaken() {
        SyncedServers s = servers();
        Map<String, @Nullable JsonNode> came = new HashMap<>();
        came.put(GAMES, TextNode.valueOf("on"));
        came.put("223456789012345678", JsonNodeFactory.instance.objectNode().put("on", "yes").put("account", ACCOUNT));
        came.put("323456789012345678", JsonNodeFactory.instance.objectNode().put("on", true));
        assertFalse(s.adopt(came));
        assertEquals(Map.of(), s.here());
        assertEquals(List.of(), asked);
    }

    @Test
    void nothingIsAskedOfTheBridgeWhenNothingIsDueNorWhenItsAlreadySo() throws Exception {
        SyncedServers s = servers();
        s.chosen(GAMES, true); // made here: nothing to do
        s.apply().get();
        assertEquals(0, lists.get(), "the bridge's list not even asked");
        assertTrue(s.adopt(one(GAMES, choice(false, ACCOUNT)))); // the bridge lists it off already
        s.apply().get();
        s.apply().get();
        assertEquals(List.of(), asked);
        assertEquals(1, lists.get(), "the list asked once, while something was due; settled since");
    }

    @Test
    void aNewChoiceFromElsewhereIsTriedAgainEvenAfterAnEarlierOne() throws Exception {
        SyncedServers s = servers();
        assertTrue(s.adopt(one(GAMES, choice(true, ACCOUNT))));
        s.apply().get();
        assertTrue(s.adopt(one(GAMES, choice(false, ACCOUNT))));
        s.apply().get();
        assertTrue(s.adopt(one(GAMES, choice(true, ACCOUNT))));
        s.apply().get();
        assertEquals(List.of(GAMES + "=true", GAMES + "=true"), asked, "the list says it's off each time: each new choice once");
    }

    @Test
    void aFailureOfTheBridgeNeverBreaksTheRound() throws Exception {
        SyncedServers s = new SyncedServers(dir.resolve("discord-servers.json"), new SyncedServers.Bridge(() -> account,
            () -> CompletableFuture.failedFuture(new IllegalStateException("no answer")), (id, on) -> {
                throw new IllegalStateException("never asked");
            }));
        assertTrue(s.adopt(one(GAMES, choice(true, ACCOUNT))));
        s.apply().get(); // completes
        assertEquals(Map.of(GAMES, choice(true, ACCOUNT)), s.here(), "kept for when the bridge answers");
    }

    private static Map<String, @Nullable JsonNode> one(String key, JsonNode value) {
        Map<String, @Nullable JsonNode> out = new HashMap<>();
        out.put(key, value);
        return out;
    }

    /** A choice the bridge didn't answer in time is tried again next session; one it answered (done or refused) never. */
    @Test
    void aChoiceTheBridgeDidntAnswerIsTriedAgainNextSessionAndOneItAnsweredNever() throws Exception {
        answered = false;
        SyncedServers s = servers();
        assertTrue(s.adopt(one(GAMES, choice(true, ACCOUNT))));
        s.apply().get();
        s.apply().get();
        assertEquals(List.of(GAMES + "=true"), asked, "once a session");
        answered = true;
        SyncedServers again = servers(); // Unichat started again
        again.apply().get();
        assertEquals(List.of(GAMES + "=true", GAMES + "=true"), asked);
        servers().apply().get();
        assertEquals(2, asked.size(), "answered: settled for good");
    }

    /** Two runs never overlap: the second starts once the first is done. */
    @Test
    void twoRunsNeverOverlap() throws Exception {
        CompletableFuture<List<DiscordGuild>> list = new CompletableFuture<>();
        SyncedServers s = new SyncedServers(dir.resolve("discord-servers.json"), new SyncedServers.Bridge(() -> account, () -> {
            lists.incrementAndGet();
            return list;
        }, (id, on) -> {
            asked.add(id + "=" + on);
            return CompletableFuture.completedFuture(true);
        }));
        assertTrue(s.adopt(one(GAMES, choice(true, ACCOUNT)))); // the first run, waiting for the list
        CompletableFuture<Void> second = s.apply();
        assertEquals(1, lists.get());
        assertFalse(second.isDone(), "waits for the first");
        list.complete(List.of(new DiscordGuild(GAMES, "Games", false)));
        second.get();
        assertEquals(List.of(GAMES + "=true"), asked, "made once");
        assertEquals(1, lists.get(), "the second found nothing due");
    }

    /** A switch the bridge took while no account showed connected keeps the account it was chosen on before. */
    @Test
    void aChoiceMadeWithoutAnAccountShowingKeepsTheOneBefore() {
        SyncedServers s = servers();
        s.chosen(GAMES, true);
        account = null;
        s.chosen(GAMES, false);
        assertEquals(Map.of(GAMES, choice(false, ACCOUNT)), s.here());
        s.chosen("223456789012345678", true);
        assertEquals(java.util.Set.of(GAMES), s.here().keySet(), "none before: nothing kept");
    }
}
