package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A bridge's com.beeper.message_send_status says whether a message reached the network: one it couldn't send shows as failed. */
class SendStatusTest {
    private static final String ME = "@me:example.org";
    private static final String BOT = "@telegrambot:example.org";
    private static final String ROOM = "!c:example.org";
    private SyncProcessor proc;

    @BeforeEach
    void setUp() {
        proc = new SyncProcessor(ME);
    }

    private void sync(String... events) {
        try {
            proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':["
                    + String.join(",", events) + "]}}}}}").replace('\'', '"')), true);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static String message(String id, String sender) {
        return "{'type':'m.sticker','event_id':'" + id + "','sender':'" + sender + "','origin_server_ts':1,"
                + "'content':{'body':'sticker','url':'mxc://s/a','info':{'mimetype':'image/webp'}}}";
    }

    private static String status(String id, String target, String status) {
        return "{'type':'com.beeper.message_send_status','event_id':'" + id + "','sender':'" + BOT + "','origin_server_ts':2,"
                + "'content':{'network':'telegram','status':'" + status + "','reason':'m_unsupported',"
                + "'m.relates_to':{'rel_type':'m.reference','event_id':'" + target + "'}}}";
    }

    private @Nullable Message byId(String id) {
        return Present.of(proc.room(ROOM)).byId.get(id);
    }

    @Test
    void aMessageTheBridgeCouldNotSendShowsAsFailed() {
        sync(message("$m", ME), status("$s", "$m", "FAIL_PERMANENT"));
        assertEquals(MessageStatus.FAILED, Present.of(byId("$m")).status());
        assertEquals(1, Present.of(proc.room(ROOM)).timeline.size(), "the status itself is not a message");
    }

    @Test
    void aRetriableFailureThatLaterSucceedsIsSentAgain() {
        sync(message("$m", ME), status("$s1", "$m", "FAIL_RETRIABLE"));
        assertEquals(MessageStatus.FAILED, Present.of(byId("$m")).status());
        sync(status("$s2", "$m", "SUCCESS"));
        assertEquals(MessageStatus.SENT, Present.of(byId("$m")).status());
    }

    @Test
    void theStatusReachesWhoeverWaitsForIt() throws Exception {
        SyncProcessor.Result r = proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':["
                + message("$m", ME) + "," + status("$s", "$m", "SUCCESS") + "]}}}}}").replace('\'', '"')), true);
        assertEquals("SUCCESS", r.sendStatuses.get("$m"), "a batch sends the next file only once the network has this one");
    }

    @Test
    void successNeverUndoesARead() {
        sync(message("$m", ME));
        Present.of(byId("$m")).setStatus(MessageStatus.READ);
        sync(status("$s", "$m", "SUCCESS"));
        assertEquals(MessageStatus.READ, Present.of(byId("$m")).status());
    }

    @Test
    void aStatusThatArrivesFirstWaitsForItsMessage() {
        sync(status("$s", "$m", "FAIL_PERMANENT"));
        sync(message("$m", ME));
        assertEquals(MessageStatus.FAILED, Present.of(byId("$m")).status());
    }

    @Test
    void onlyOurOwnMessagesTakeAStatus() {
        sync(message("$m", "@telegram_1:example.org"), status("$s", "$m", "FAIL_PERMANENT"));
        assertEquals(MessageStatus.SENT, Present.of(byId("$m")).status());
    }

    @Test
    void pendingChangesNothing() {
        sync(message("$m", ME), status("$s", "$m", "PENDING"));
        assertEquals(MessageStatus.SENT, Present.of(byId("$m")).status());
    }


    private static String refused(String id, String target, String error) {
        return "{'type':'com.beeper.message_send_status','event_id':'" + id + "','sender':'" + BOT + "','origin_server_ts':2,"
                + "'content':{'network':'discord','status':'FAIL_PERMANENT','reason':'m.no_permission','error':'" + error + "',"
                + "'m.relates_to':{'rel_type':'m.reference','event_id':'" + target + "'}}}";
    }

    /**
     * A sticker sent as Unichat restarted reached Discord's bridge while it was still connecting: "user is not logged in"
     * and failed for good. That's the bridge not ready, not the network refusing: it's told, so the message goes again.
     */
    @Test
    void aSendRefusedWhileTheBridgeConnectsIsToldApart() throws Exception {
        proc.sendsAgain(id -> true); // both sent from here
        SyncProcessor.Result r = proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':["
                + message("$m", ME) + "," + refused("$s", "$m", "user is not logged in and portal does not have webhook")
                + "," + message("$n", ME) + "," + refused("$t", "$n", "the network refused it") + "]}}}}}").replace('\'', '"')), true);
        assertEquals(java.util.Map.of("$m", ROOM), r.sendAgain, "only the one the bridge wasn't ready for");
    }

    /** Sent again once the bridge was ready, the failed one is redacted: it leaves the chat, it isn't a "deleted" message. */
    @Test
    void aFailedMessageOfMineRedactedLeavesTheChat() {
        sync(message("$m", ME), status("$s", "$m", "FAIL_PERMANENT"));
        sync("{'type':'m.room.redaction','event_id':'$r','sender':'" + ME + "','origin_server_ts':3,'redacts':'$m','content':{'redacts':'$m'}}");
        assertNull(byId("$m"));
        assertEquals(0, Present.of(proc.room(ROOM)).timeline.size());
    }

    /** What Discord's bridge sent as the Mac went from the phone's hotspot to the Wi-Fi (2026-11-28). */
    private static final String RESET = "Post \\\"https://discord.com/api/v9/channels/1/messages\\\": read tcp 192.168.2.30:51234->162.159.135.232:443: read: connection reset by peer";

    private static String failed(String id, String target, String status, String error) {
        return "{'type':'com.beeper.message_send_status','event_id':'" + id + "','sender':'" + BOT + "','origin_server_ts':2,"
                + "'content':{'network':'discord','status':'" + status + "','reason':'m.event_not_handled','error':'" + error + "',"
                + "'m.relates_to':{'rel_type':'m.reference','event_id':'" + target + "'}}}";
    }

    private SyncProcessor.Result result(String... events) throws com.fasterxml.jackson.core.JsonProcessingException {
        return proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':["
                + String.join(",", events) + "]}}}}}").replace('\'', '"')), true);
    }

    /** A network that wasn't there: the message goes again by itself and shows as sending, waiting, nothing technical. */
    @Test
    void aMessageTheNetworkWasntThereForWaitsForTheConnectionInsteadOfFailing() throws Exception {
        proc.sendsAgain(id -> true);
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        Message m = Present.of(byId("$m"));
        assertEquals(MessageStatus.SENDING, m.status());
        assertEquals("Esperando conexión…", m.sendNote());
        assertEquals(java.util.Map.of("$m", ROOM), r.sendAgain);
        assertTrue(Present.of(r.sendErrors.get("$m")).contains("connection reset"), "the bridge's own words go to the log");
    }

    /** Some bridges call a lost connection permanent: Go's words for it are what count. */
    @Test
    void aNetworkErrorGoesAgainWhateverStatusTheBridgeGaveIt() throws Exception {
        proc.sendsAgain(id -> true);
        SyncProcessor.Result r = result(message("$m", ME),
                failed("$s", "$m", "FAIL_PERMANENT", "dial tcp: lookup discord.com: no such host"),
                message("$n", ME), failed("$t", "$n", "FAIL_PERMANENT", "failed to WebSocket dial: i/o timeout"));
        assertEquals(java.util.Set.of("$m", "$n"), r.sendAgain.keySet());
    }

    /** One that won't go again (tries used up, or not sent from here) fails, saying why in the person's words. */
    @Test
    void aMessageThatWontGoAgainFailsWithTheReasonInThePersonsWords() throws Exception {
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        Message m = Present.of(byId("$m"));
        assertEquals(MessageStatus.FAILED, m.status());
        assertEquals(SendFailure.noConnection(Present.of(proc.room(ROOM)).chat.network()), m.sendNote());
        assertFalse(String.valueOf(m.sendNote()).contains("tcp"));
        assertTrue(r.sendAgain.isEmpty());
    }

    /** The network saying no is no connection problem: failed at once, as before, the bridge's notice saying why. */
    @Test
    void aRefusalFailsAtOnceAndIsNeverSentAgain() throws Exception {
        proc.sendsAgain(id -> true);
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_PERMANENT", "unsupported media type (video/webm in fi.mau.gif)"));
        Message m = Present.of(byId("$m"));
        assertEquals(MessageStatus.FAILED, m.status());
        assertNull(m.sendNote());
        assertTrue(r.sendAgain.isEmpty());
    }

    @Test
    void oneThatWaitedAndWentShowsSentWithoutItsNote() throws Exception {
        proc.sendsAgain(id -> true);
        result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        result(status("$s2", "$m", "SUCCESS"));
        assertEquals(MessageStatus.SENT, Present.of(byId("$m")).status());
        assertNull(Present.of(byId("$m")).sendNote());
    }

    /** Sent again, the one that waited is redacted: it leaves the chat like a failed one. */
    @Test
    void oneThatWaitedAndWasSentAgainLeavesTheChat() throws Exception {
        proc.sendsAgain(id -> true);
        result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        sync("{'type':'m.room.redaction','event_id':'$r','sender':'" + ME + "','origin_server_ts':3,'redacts':'$m','content':{'redacts':'$m'}}");
        assertNull(byId("$m"));
    }

    private static String notice(String id, String body) {
        return "{'type':'m.room.message','event_id':'" + id + "','sender':'" + BOT + "','origin_server_ts':3,"
                + "'content':{'msgtype':'m.notice','body':'" + body + "'}}";
    }

    /**
     * The bridge's notice with Go's error ("⚠ Your message may not have been bridged: Post …: read tcp …") is never
     * shown: the message's own note says it. A refusal's notice stays, it's the only place that says why.
     */
    @Test
    void theBridgesNoticeOfALostConnectionIsNotShownButARefusalsIs() throws Exception {
        result(message("$m", ME),
                notice("$a", "\u26a0 Your message may not have been bridged: " + RESET),
                notice("$b", "\u26a0\ufe0f Your message was not bridged: dial tcp: lookup discord.com: no such host"),
                notice("$c", "\u26a0 Your message was not bridged: unsupported media type (audio/ogg in m.audio)"));
        assertNull(byId("$a"));
        assertNull(byId("$b"));
        assertEquals("\u26a0 Your message was not bridged: unsupported media type (audio/ogg in m.audio)", Present.of(byId("$c")).body());
    }
}
