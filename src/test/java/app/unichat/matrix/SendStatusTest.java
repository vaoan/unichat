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
        proc.sendStatus.sendsAgain((id, why) -> true); // both sent from here
        SyncProcessor.Result r = proc.process(MatrixClient.JSON.readTree(("{'rooms':{'join':{'" + ROOM + "':{'timeline':{'events':["
                + message("$m", ME) + "," + refused("$s", "$m", "user is not logged in and portal does not have webhook")
                + "," + message("$n", ME) + "," + refused("$t", "$n", "the network refused it") + "]}}}}}").replace('\'', '"')), true);
        assertEquals(java.util.Map.of("$m", SendFailure.NOT_READY), r.sendAgain, "only the one the bridge wasn't ready for");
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
        proc.sendStatus.sendsAgain((id, why) -> true);
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        Message m = Present.of(byId("$m"));
        assertEquals(MessageStatus.SENDING, m.status());
        assertEquals("Esperando conexión…", m.sendNote());
        assertEquals(java.util.Map.of("$m", SendFailure.NETWORK), r.sendAgain);
        assertTrue(Present.of(r.sendErrors.get("$m")).contains("connection reset"), "the bridge's own words go to the log");
    }

    /** Some bridges call a lost connection permanent: Go's words for it are what count. */
    @Test
    void aNetworkErrorGoesAgainWhateverStatusTheBridgeGaveIt() throws Exception {
        proc.sendStatus.sendsAgain((id, why) -> true);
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
        proc.sendStatus.sendsAgain((id, why) -> true);
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_PERMANENT", "unsupported media type (video/webm in fi.mau.gif)"));
        Message m = Present.of(byId("$m"));
        assertEquals(MessageStatus.FAILED, m.status());
        assertNull(m.sendNote());
        assertTrue(r.sendAgain.isEmpty());
    }

    @Test
    void oneThatWaitedAndWentShowsSentWithoutItsNote() throws Exception {
        proc.sendStatus.sendsAgain((id, why) -> true);
        result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        result(status("$s2", "$m", "SUCCESS"));
        assertEquals(MessageStatus.SENT, Present.of(byId("$m")).status());
        assertNull(Present.of(byId("$m")).sendNote());
    }

    /** Sent again, the one that waited is redacted: it leaves the chat like a failed one. */
    @Test
    void oneThatWaitedAndWasSentAgainLeavesTheChat() throws Exception {
        proc.sendStatus.sendsAgain((id, why) -> true);
        result(message("$m", ME), failed("$s", "$m", "FAIL_RETRIABLE", RESET));
        sync("{'type':'m.room.redaction','event_id':'$r','sender':'" + ME + "','origin_server_ts':3,'redacts':'$m','content':{'redacts':'$m'}}");
        assertNull(byId("$m"));
    }

    private static final String DISCORD_BOT = "@discordbot:example.org";
    /** In a Discord DM, mautrix-discord writes its notices as the other person's ghost. */
    private static final String GHOST = "@discord_123:example.org";

    /** A Discord DM: me and the other person's ghost. */
    private static String discordRoom() {
        return "{'type':'m.bridge','state_key':'x','sender':'" + DISCORD_BOT + "','event_id':'$b','origin_server_ts':1,"
                + "'content':{'protocol':{'id':'discord'}}}," + member(ME) + "," + member(GHOST);
    }

    private static String member(String who) {
        return "{'type':'m.room.member','state_key':'" + who + "','sender':'" + who + "','event_id':'$j" + who.hashCode() + "',"
                + "'origin_server_ts':1,'content':{'membership':'join'}}";
    }

    /** mautrix-discord v0.7.7's notice: no relation (sendErrorMessage). */
    private static String notice(String id, String sender, String body) {
        return "{'type':'m.room.message','event_id':'" + id + "','sender':'" + sender + "','origin_server_ts':3,"
                + "'content':{'msgtype':'m.notice','body':'" + body + "'}}";
    }

    /** bridgev2's: from its bot, in reply to the message (ToNoticeEvent). */
    private static String replyNotice(String id, String about, String body) {
        return "{'type':'m.room.message','event_id':'" + id + "','sender':'" + DISCORD_BOT + "','origin_server_ts':3,"
                + "'content':{'msgtype':'m.notice','body':'" + body + "','m.relates_to':{'m.in_reply_to':{'event_id':'" + about + "'}}}}";
    }

    private static final String LOST = "\u26a0 Your message may not have been bridged: " + RESET;

    /**
     * The bridge's notice with Go's error ("⚠ Your message may not have been bridged: Post …: read tcp …") is never
     * shown: the message's own note says it. A refusal's notice stays, it's the only place that says why.
     */
    @Test
    void theBridgesNoticeOfALostConnectionIsNotShownButARefusalsIs() throws Exception {
        result(discordRoom());
        result(message("$m", ME),
                notice("$a", GHOST, LOST),
                notice("$b", DISCORD_BOT, "\u26a0\ufe0f Your message was not bridged: dial tcp: lookup discord.com: no such host"),
                replyNotice("$d", "$m", "\u26a0\ufe0f Your message may not have been bridged: wsarecv: An existing connection was forcibly closed by the remote host."),
                notice("$c", DISCORD_BOT, "\u26a0 Your message was not bridged: unsupported media type (audio/ogg in m.audio)"));
        assertNull(byId("$a"), "mautrix-discord's, as the DM's ghost");
        assertNull(byId("$b"), "as its bot");
        assertNull(byId("$d"), "bridgev2's, in reply to my message (Windows' words)");
        assertEquals("\u26a0 Your message was not bridged: unsupported media type (audio/ogg in m.audio)", Present.of(byId("$c")).body());
    }

    /** The same words from anyone but the chat's bridge, as text, or about someone else's message, stay. */
    @Test
    void aForgedNoticeStays() throws Exception {
        result(discordRoom());
        result(message("$m", ME), message("$theirs", GHOST),
                notice("$a", "@someone:example.org", LOST),
                notice("$b", "@telegrambot:example.org", LOST),
                "{'type':'m.room.message','event_id':'$c','sender':'" + GHOST + "','origin_server_ts':3,"
                        + "'content':{'msgtype':'m.text','body':'" + LOST + "'}}",
                replyNotice("$d", "$theirs", LOST));
        for (String id : java.util.List.of("$a", "$b", "$c", "$d")) assertEquals(LOST.replace("\\\"", "\""), Present.of(byId(id)).body(), id);
    }

    /** An edit's, a reaction's or a redaction's notice isn't one of a message that goes again: it stays, nothing else says it. */
    @Test
    void aNoticeForAReactionOrARedactionStays() throws Exception {
        result(discordRoom());
        result(message("$m", ME),
                notice("$a", DISCORD_BOT, "\u26a0 Your reaction may not have been bridged: " + RESET),
                notice("$b", DISCORD_BOT, "\u26a0 Your redaction may not have been bridged: " + RESET));
        assertTrue(byId("$a") != null && byId("$b") != null);
    }

    /** A conversion's refusal can say EOF ("unexpected EOF" from ffmpeg): permanent, it fails at once as before. */
    @Test
    void aPermanentRefusalSayingEofIsNoLostConnection() throws Exception {
        proc.sendStatus.sendsAgain((id, why) -> true);
        SyncProcessor.Result r = result(message("$m", ME), failed("$s", "$m", "FAIL_PERMANENT", "failed to convert: unexpected EOF"),
                message("$n", ME), failed("$t", "$n", "FAIL_PERMANENT", "wsasend: An existing connection was forcibly closed by the remote host."));
        assertEquals(java.util.Set.of("$n"), r.sendAgain.keySet(), "only unmistakable connection words (Windows' here) make a permanent one a lost connection");
        assertEquals(MessageStatus.FAILED, Present.of(byId("$m")).status());
    }

    /** What "it went anyway" reads: a later message of mine saying the same (the bridge bringing it back), never someone else's. */
    @Test
    void aLaterMessageOfMineSayingTheSameIsOneThatWentAnyway() throws Exception {
        String text = "{'type':'m.room.message','event_id':'%s','sender':'%s','origin_server_ts':%d,'content':{'msgtype':'m.text','body':'%s'}}";
        result(text.formatted("$m", ME, 1, "hola"), text.formatted("$x", GHOST, 2, "hola"), text.formatted("$y", ME, 3, "otra cosa"));
        MatrixRoom room = Present.of(proc.room(ROOM));
        assertNull(room.broughtBack("$m", "hola"), "someone else's hola, or another text of mine, isn't it");
        result(text.formatted("$n", ME, 4, "hola"));
        assertEquals("$n", room.broughtBack("$m", "hola"));
        assertNull(room.broughtBack("$n", "hola"), "nothing after the newest");
        // Edited meanwhile (it says something else here now): what came back says what was first sent.
        Present.of(byId("$m")).setBody("hola, qué tal");
        assertEquals("$n", room.broughtBack("$m", "hola"), "matched on the first text, not the edited one");
    }

    /** In a group a ghost's notice with no relation is a stranger's to write as far as Unichat can tell: it stays. */
    @Test
    void aGhostsNoticeInAGroupStays() throws Exception {
        result(discordRoom() + "," + member("@discord_456:example.org"));
        result(message("$m", ME), notice("$a", GHOST, LOST));
        assertEquals(LOST.replace("\\\"", "\""), Present.of(byId("$a")).body());
    }
}
