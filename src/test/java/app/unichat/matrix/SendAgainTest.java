package app.unichat.matrix;

import app.unichat.bridge.BridgeStates;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message a bridge couldn't send because the network wasn't there (a laptop going from the phone's hotspot to the
 * Wi-Fi) goes again by itself: after its pause, once its bridge is connected, never twice, at most three tries and within
 * the hour. Pauses are zero and the clock is the test's: nothing waits for time.
 */
class SendAgainTest {
    private static final String CHAT = "!c:example.org";

    private final List<String> sent = new CopyOnWriteArrayList<>();
    private final List<String> redacted = new CopyOnWriteArrayList<>();
    private final List<String> gaveUp = new CopyOnWriteArrayList<>();
    private final AtomicBoolean wentAnyway = new AtomicBoolean();
    private final AtomicLong now = new AtomicLong(1_000);
    private int next;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private SendAgain again;

    @BeforeEach
    void setUp() {
        again = new SendAgain(new SendAgain.Wire() {
            @Override public @Nullable String send(String chatId, String type, ObjectNode content) {
                sent.add(content.path("body").asText());
                next++;
                return "$again" + next;
            }

            @Override public void redact(String chatId, String eventId) { redacted.add(eventId); }

            @Override public boolean wentAnyway(String chatId, String eventId) { return wentAnyway.get(); }

            @Override public void gaveUp(String chatId, String eventId) { gaveUp.add(eventId); }
        }, Runnable::run);
        again.retrySeconds(0);
        again.clock(now::get);
    }

    private void send(String id) {
        ObjectNode content = MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "hola");
        again.sent(id, CHAT, "m.room.message", content);
    }

    @Test
    void itGoesAgainAfterItsPauseAndTheFailedOneLeaves() throws Exception {
        send("$m");
        assertTrue(again.goesAgain("$m"));
        again.sendAgainWhenReady("$m").get();
        assertEquals(List.of("hola"), sent);
        assertEquals(List.of("$m"), redacted);
    }

    /** While its bridge is still reconnecting it waits, as sending, and goes when the bridge says it's connected. */
    @Test
    void itWaitsForItsBridgeToBeConnectedAgain() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m").get();
        assertTrue(sent.isEmpty(), "not while the bridge is reconnecting");
        assertTrue(again.goesAgain("$m"), "still going: shown as sending, not failed");
        again.bridgesChanged();
        assertTrue(sent.isEmpty(), "a report that it's still reconnecting changes nothing");
        connected.set(true);
        again.bridgesChanged();
        assertEquals(List.of("hola"), sent);
        assertEquals(List.of("$m"), redacted);
    }

    /** The bridge's own live reports are the signal: disconnected, it waits; connected again, it goes. */
    @Test
    void itFollowsTheBridgesLiveStates() throws Exception {
        BridgeStates states = new BridgeStates();
        states.record("discord", MatrixClient.JSON.readTree(
                "{\"state_event\":\"TRANSIENT_DISCONNECT\",\"remote_id\":\"1\",\"error\":\"failed to WebSocket dial\"}"), 1);
        again.follow(states, chat -> "discord");
        send("$m");
        again.sendAgainWhenReady("$m").get();
        assertTrue(sent.isEmpty());
        states.record("discord", MatrixClient.JSON.readTree("{\"state_event\":\"CONNECTED\",\"remote_id\":\"1\"}"), 2);
        assertEquals(List.of("hola"), sent);
        again.unfollow();
    }

    /** The same failure heard twice (the sync, then its message loading), and reports in between: one send. */
    @Test
    void neverTwice() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m").get();
        again.sendAgainWhenReady("$m").get();
        connected.set(true);
        again.bridgesChanged();
        again.bridgesChanged();
        again.sendAgainWhenReady("$m").get();
        assertEquals(List.of("hola"), sent);
    }

    /** A send whose answer was lost may still have gone: the bridge brought it back, so it's only taken away. */
    @Test
    void oneThatWentAnywayIsNotSentAgain() throws Exception {
        wentAnyway.set(true);
        send("$m");
        again.sendAgainWhenReady("$m").get();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$m"), redacted);
    }

    /** An hour on, it's no longer what the person meant to say now: it fails for good instead of going. */
    @Test
    void anHourWithoutTheBridgeFailsItForGood() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m").get();
        now.addAndGet(SendAgain.GIVE_UP_MS);
        connected.set(true);
        again.bridgesChanged();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$m"), gaveUp);
        assertFalse(again.goesAgain("$m"));
    }

    @Test
    void atMostThreeTries() throws Exception {
        send("$m");
        String id = "$m";
        for (int i = 1; i <= SendAgain.MOST_TRIES; i++) {
            assertTrue(again.goesAgain(id), "try " + i);
            again.sendAgainWhenReady(id).get();
            id = "$again" + i;
        }
        assertEquals(SendAgain.MOST_TRIES, sent.size());
        assertFalse(again.goesAgain(id), "the last one failing fails for good");
        again.sendAgainWhenReady(id).get();
        assertEquals(SendAgain.MOST_TRIES, sent.size());
    }

    @Test
    void onlyWhatWasSentFromHere() throws Exception {
        assertFalse(again.goesAgain("$unknown"));
        again.sendAgainWhenReady("$unknown").get();
        send("$file");
        again.forget("$file");
        assertFalse(again.goesAgain("$file"), "the upload queue sends its files again itself");
        assertTrue(sent.isEmpty());
    }
}
