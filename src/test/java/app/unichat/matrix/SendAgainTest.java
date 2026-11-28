package app.unichat.matrix;

import app.unichat.bridge.BridgeStates;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static app.unichat.matrix.SendFailure.NETWORK;
import static app.unichat.matrix.SendFailure.NOT_READY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A message a bridge couldn't send because the network wasn't there (a laptop going from the phone's hotspot to the
 * Wi-Fi) goes again by itself: after its pause, once its bridge is connected and a settle, never twice, within the hour.
 * Pauses and the settle are zero and the wall clock is the test's: nothing waits for time.
 */
class SendAgainTest {
    private static final String CHAT = "!c:example.org";

    /** What went: "body as txn". */
    private final List<String> sent = new CopyOnWriteArrayList<>();
    private final List<String> redacted = new CopyOnWriteArrayList<>();
    private final List<String> gaveUp = new CopyOnWriteArrayList<>();
    /** The event the network has after all, if any. */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable String> wentAnyway = new java.util.concurrent.atomic.AtomicReference<>();
    /** The text each event the network has was edited to: "event: text". */
    private final List<String> edits = new CopyOnWriteArrayList<>();
    /** Done while a send is on its way (what arrives meanwhile: a delete, an edit). */
    private volatile Runnable whileSending = () -> { };
    /** Sends our server refuses before it takes one. */
    private final AtomicInteger refusals = new AtomicInteger();
    private final AtomicLong wall = new AtomicLong(1_000);
    private final AtomicInteger txns = new AtomicInteger();
    private final AtomicInteger next = new AtomicInteger();
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private SendAgain again;

    @BeforeEach
    void setUp() {
        again = new SendAgain(new SendAgain.Wire() {
            @Override public @Nullable String send(String chatId, String type, String txn, ObjectNode content) throws IOException {
                whileSending.run();
                if (refusals.getAndDecrement() > 0) throw new IOException("our server didn't answer");
                sent.add(content.path("body").asText() + " as " + txn);
                return "$again" + next.incrementAndGet();
            }

            @Override public void redact(String chatId, String eventId) { redacted.add(eventId); }

            @Override public @Nullable String wentAnyway(String chatId, String eventId, String body) { return wentAnyway.get(); }

            @Override public void sendEdit(String chatId, String eventId, String text) { edits.add(eventId + ": " + text); }

            @Override public void gaveUp(String chatId, String eventId, boolean loggedOut) {
                gaveUp.add(eventId + (loggedOut ? " logged out" : " no connection"));
            }
        }, Runnable::run, () -> "txn" + txns.incrementAndGet());
        again.retrySeconds(0);
        again.settleSeconds(0);
        again.clock(wall::get);
        again.delays(this::later);
    }

    /** What's for later (the hour's end) waits for the test; pauses of zero run now. */
    private final List<Runnable> forLater = new CopyOnWriteArrayList<>();

    private void later(long ms, Runnable r) {
        if (ms == 0) r.run();
        else forLater.add(r);
    }

    private void send(String id) {
        ObjectNode content = MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "hola");
        again.sent(id, CHAT, "m.room.message", content);
    }

    @Test
    void itGoesAgainAfterItsPauseAndTheFailedOneLeaves() throws Exception {
        send("$m");
        assertTrue(again.goesAgain("$m", NETWORK));
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(List.of("hola as txn1"), sent);
        assertEquals(List.of("$m"), redacted);
    }

    /** While its bridge is still reconnecting it waits, as sending, and goes when the bridge says it's connected. */
    @Test
    void itWaitsForItsBridgeToBeConnectedAgain() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty(), "not while the bridge is reconnecting");
        assertTrue(again.goesAgain("$m", NETWORK), "still going: shown as sending, not failed");
        again.bridgesChanged();
        assertTrue(sent.isEmpty(), "a report that it's still reconnecting changes nothing");
        connected.set(true);
        again.bridgesChanged();
        assertEquals(List.of("hola as txn1"), sent);
        assertEquals(List.of("$m"), redacted);
    }

    /** The bridge's own live reports are the signal: disconnected, it waits; connected again, it goes. */
    @Test
    void itFollowsTheBridgesLiveStates() throws Exception {
        BridgeStates states = new BridgeStates();
        report(states, "TRANSIENT_DISCONNECT", 1);
        again.follow(states, chat -> "discord");
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        report(states, "CONNECTED", 2);
        assertEquals(List.of("hola as txn1"), sent);
        again.unfollow();
    }

    /** An account logged out won't come back by waiting: it fails at once, saying so. */
    @Test
    void aLoggedOutAccountFailsItSayingSo() throws Exception {
        BridgeStates states = new BridgeStates();
        report(states, "BAD_CREDENTIALS", 1);
        again.follow(states, chat -> "discord");
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$m logged out"), gaveUp);
        again.unfollow();
    }

    private static void report(BridgeStates states, String event, long at) throws JsonProcessingException {
        states.record("discord", MatrixClient.JSON.readTree("{\"state_event\":\"" + event + "\",\"remote_id\":\"1\"}"), at);
    }

    /** The same failure heard twice (the sync, then its message loading), and reports in between: one send. */
    @Test
    void neverTwice() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        again.sendAgainWhenReady("$m", NETWORK).get();
        connected.set(true);
        again.bridgesChanged();
        again.bridgesChanged();
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(1, sent.size());
    }

    /** It went after all (the bridge said so, or brought it back): only the failed one is taken away. */
    @Test
    void oneThatWentAnywayIsNotSentAgain() throws Exception {
        wentAnyway.set("$back");
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$m"), redacted);
    }

    /** Deleted, or its success heard, while it waited: it never goes. */
    @Test
    void oneTakenBackWhileItWaitsNeverGoes() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        again.cancel("$m");
        connected.set(true);
        again.bridgesChanged();
        assertTrue(sent.isEmpty());
        assertFalse(again.goesAgain("$m", NETWORK));
    }

    /** Edited while it waited: the edit is what goes. */
    @Test
    void oneEditedWhileItWaitsGoesAsEdited() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(again.edited("$m", "hola, ¿qué tal?", c -> c.put("body", "hola, ¿qué tal?")), "it was waiting: the edit goes with it");
        connected.set(true);
        again.bridgesChanged();
        assertEquals(List.of("hola, ¿qué tal? as txn1"), sent);
        assertFalse(again.edited("$unknown", "x", c -> c), "nothing waits for it: the edit goes as an edit");
        assertTrue(edits.isEmpty(), "what went already says it");
    }

    /** An hour on by the wall clock (a night asleep counts), it's no longer what the person meant to say now. */
    @Test
    void anHourWithoutTheBridgeFailsItForGood() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        wall.addAndGet(SendAgain.GIVE_UP_MS);
        connected.set(true);
        again.bridgesChanged();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$m no connection"), gaveUp);
        assertFalse(again.goesAgain("$m", NETWORK));
    }

    /** With no report from its bridge all that while, the hour's own end fails it. */
    @Test
    void theHoursEndFailsWhatStillWaits() throws Exception {
        again.ready(chat -> false);
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(gaveUp.isEmpty());
        forLater.forEach(Runnable::run);
        assertEquals(List.of("$m no connection"), gaveUp);
    }

    /** A bridge that wasn't connected never sent it: three tries. A lost connection may have lost only the answer: one. */
    @Test
    void threeTriesForABridgeNotReadyOneForALostConnection() throws Exception {
        send("$m");
        String id = "$m";
        for (int i = 1; i <= SendAgain.MOST_TRIES; i++) {
            assertTrue(again.goesAgain(id, NOT_READY), "try " + i);
            again.sendAgainWhenReady(id, NOT_READY).get();
            id = "$again" + i;
        }
        assertEquals(SendAgain.MOST_TRIES, sent.size());
        assertFalse(again.goesAgain(id, NOT_READY), "the last one failing fails for good");

        send("$n");
        again.sendAgainWhenReady("$n", NETWORK).get();
        assertFalse(again.goesAgain("$again" + next.get(), NETWORK), "sent again once: failing again, it fails");
    }

    /** Our own server not answering: it waits the next pause and goes with the same transaction id, one event. */
    @Test
    void aTryOurServerDidntTakeGoesAgainAsTheSameTransaction() throws Exception {
        refusals.set(1);
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(List.of("hola as txn1"), sent, "the next pause, the same txn: the server dedupes a repeat");
        assertEquals(1, txns.get());
    }

    @Test
    void onlyWhatWasSentFromHere() throws Exception {
        assertFalse(again.goesAgain("$unknown", NETWORK));
        again.sendAgainWhenReady("$unknown", NETWORK).get();
        assertTrue(sent.isEmpty());
    }

    /**
     * Edited while it waited, but the network had the first one after all (the bridge brought it back saying the first
     * text): no second message; the copy the network has gets the edit.
     */
    @Test
    void anEditOfOneThatWentAnywayGoesAsAnEditOfWhatTheNetworkHas() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        again.edited("$m", "hola, ¿qué tal?", c -> c.put("body", "hola, ¿qué tal?"));
        wentAnyway.set("$back");
        connected.set(true);
        again.bridgesChanged();
        assertTrue(sent.isEmpty());
        assertEquals(List.of("$back: hola, ¿qué tal?"), edits);
        assertEquals(List.of("$m"), redacted);
    }

    /** The network had the very event (its success heard late): it stays, edited, never redacted. */
    @Test
    void theEventItselfThatWentIsKeptAndEdited() throws Exception {
        send("$m");
        again.ready(chat -> false);
        again.sendAgainWhenReady("$m", NETWORK).get();
        again.edited("$m", "editado", c -> c.put("body", "editado"));
        wentAnyway.set("$m");
        again.ready(chat -> true);
        again.bridgesChanged();
        assertEquals(List.of("$m: editado"), edits);
        assertTrue(redacted.isEmpty(), "the network's own copy is never taken away");
    }

    /** An edit arriving while it's being sent waits for it, then goes as an edit of what was sent. */
    @Test
    void anEditWhileItsBeingSentGoesAsAnEditOfWhatWent() throws Exception {
        send("$m");
        whileSending = () -> again.edited("$m", "editado", c -> c.put("body", "editado"));
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(List.of("hola as txn1"), sent);
        assertEquals(List.of("$again1: editado"), edits);
    }

    /** Deleted while it's being sent: what went is taken back too. */
    @Test
    void deletedWhileItsBeingSentTakesBackWhatWent() throws Exception {
        send("$m");
        whileSending = () -> again.cancel("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(List.of("$again1"), redacted, "the copy, and not again the one the delete took");
    }

    /** Deleted while a try our server refused was on its way: it isn't parked again. */
    @Test
    void deletedWhileATryFailsIsNotTriedAgain() throws Exception {
        refusals.set(1);
        send("$m");
        whileSending = () -> again.cancel("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        assertFalse(again.goesAgain("$m", NETWORK));
    }
}
