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
    /** What the last send carried, whole. */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable ObjectNode> lastContent = new java.util.concurrent.atomic.AtomicReference<>();
    private final List<String> gaveUp = new CopyOnWriteArrayList<>();
    /** The event the network has after all, if any. */
    private final java.util.concurrent.atomic.AtomicReference<@Nullable String> wentAnyway = new java.util.concurrent.atomic.AtomicReference<>();
    /** Done while a send is on its way (what arrives meanwhile: a delete). */
    private volatile Runnable whileSending = () -> { };
    /** Our server takes a send without saying as what. */
    private final AtomicBoolean answersWithoutId = new AtomicBoolean();
    /** Done while it's checked whether it went anyway. */
    private volatile Runnable whileChecking = () -> { };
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
                lastContent.set(content.deepCopy());
                return answersWithoutId.get() ? null : "$again" + next.incrementAndGet();
            }

            @Override public void redact(String chatId, String eventId) { redacted.add(eventId); }

            @Override public @Nullable String wentAnyway(String chatId, String eventId, String body) {
                whileChecking.run();
                return wentAnyway.get();
            }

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

    /**
     * A message just sent shows sent until its bridge's FAIL arrives, so it can be edited meanwhile: the edit went as an
     * m.replace, then the try again sent the old text and redacted the failed event, and the edit was lost without a word
     * (docs/REVIEW.md, 2026-11-28). An edit made before it starts waiting is what goes again, its reply kept.
     */
    @Test
    void anEditMadeBeforeItsFailureIsWhatGoesAgain() throws Exception {
        ObjectNode content = MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "hola");
        content.putObject("m.relates_to").putObject("m.in_reply_to").put("event_id", "$asked");
        again.sent("$m", CHAT, "m.room.message", content);
        assertTrue(again.edited("$m", MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "hola, Ana")
                .put("format", "org.matrix.custom.html").put("formatted_body", "hola, <b>Ana</b>")));
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertEquals(List.of("hola, Ana as txn1"), sent);
        ObjectNode went = java.util.Objects.requireNonNull(lastContent.get());
        assertEquals("hola, <b>Ana</b>", went.path("formatted_body").asText());
        assertEquals("$asked", went.path("m.relates_to").path("m.in_reply_to").path("event_id").asText(), "still a reply");
    }

    /**
     * A Discord channel has no missed-message backfill here, so a message whose answer alone was lost never comes back to
     * be seen, and sending it again sent it twice (docs/REVIEW.md, 2026-11-28). Where a copy wouldn't be seen, a lost
     * connection isn't sent again: it fails saying it may have gone. A bridge that wasn't ready never sent it: that still goes.
     */
    @Test
    void aLostConnectionWhereACopyWouldntBeSeenIsNeverSentAgain() {
        again.seesCopies(chat -> false);
        send("$m");
        assertFalse(again.goesAgain("$m", NETWORK));
        assertTrue(again.goesAgain("$m", NOT_READY));
    }

    @Test
    void onlyADiscordChannelHidesACopyThatWent() {
        assertFalse(SendAgain.copiesComeBack(app.unichat.model.Network.DISCORD, true), "a channel: no missed backfill");
        assertTrue(SendAgain.copiesComeBack(app.unichat.model.Network.DISCORD, false), "a DM is backfilled");
        assertTrue(SendAgain.copiesComeBack(app.unichat.model.Network.TELEGRAM, true));
    }

    /**
     * One waiting to go again is never edited: the edit is refused and the copy waiting stays as it was. The look and the
     * change were two steps (CodeQL's toctou-race-condition): a failure heard between them left the edit going while the
     * old text waited to go again. Now one, under the lock the failure takes too.
     */
    @Test
    void oneWaitingToGoAgainRefusesAnEdit() throws Exception {
        AtomicBoolean connected = new AtomicBoolean();
        again.ready(chat -> connected.get());
        send("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(again.pending("$m"), "waiting for its bridge");
        assertFalse(again.edited("$m", MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "adiós")),
                "the edit is refused");
        assertTrue(again.pending("$m"), "and it still waits");
        connected.set(true);
        again.bridgesChanged();
        assertEquals(List.of("hola as txn1"), sent, "as it was: the refused edit never reached the copy that goes");
    }

    /** An edit that takes the formatting away leaves none of the old one behind. */
    @Test
    void anEditWithoutFormattingDropsTheOldFormatting() throws Exception {
        ObjectNode content = MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "hola")
                .put("format", "org.matrix.custom.html").put("formatted_body", "<b>hola</b>");
        again.sent("$m", CHAT, "m.room.message", content);
        assertTrue(again.edited("$m", MatrixClient.JSON.createObjectNode().put("msgtype", "m.text").put("body", "adiós")));
        again.sendAgainWhenReady("$m", NETWORK).get();
        ObjectNode went = java.util.Objects.requireNonNull(lastContent.get());
        assertEquals("adiós", went.path("body").asText());
        assertFalse(went.has("formatted_body") || went.has("format"));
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

    /** The network had the very event (its success heard late): it stays, never redacted. */
    @Test
    void theEventItselfThatWentIsKept() throws Exception {
        send("$m");
        wentAnyway.set("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        assertTrue(redacted.isEmpty(), "the network's own copy is never taken away");
    }

    /** Deleted while it was being checked, and it had gone by itself: that copy is the person's to delete, not taken back here. */
    @Test
    void deletedWhileACopyThatWentByItselfIsFoundLeavesThatCopy() throws Exception {
        send("$m");
        wentAnyway.set("$back");
        whileChecking = () -> again.cancel("$m"); // the delete lands as the check runs
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(sent.isEmpty());
        assertTrue(redacted.isEmpty(), "the copy isn't ours to take back: " + redacted);
    }

    /** Deleted while it went, and our server said nothing of what it took: gone, never shown as failed. */
    @Test
    void deletedWhileItGoesIsNeverShownFailed() throws Exception {
        answersWithoutId.set(true);
        send("$m");
        whileSending = () -> again.cancel("$m");
        again.sendAgainWhenReady("$m", NETWORK).get();
        assertTrue(gaveUp.isEmpty(), gaveUp.toString());
    }
}
