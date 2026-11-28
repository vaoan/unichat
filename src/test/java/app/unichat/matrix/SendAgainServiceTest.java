package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.MediaLibrary;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Sending again what a bridge couldn't send yet, through the service against a fake homeserver: the sync's statuses
 * handed to the sender as the service does, pauses and settle of zero, run on the calling thread. The fake server
 * names the events it takes {@code $s1}, {@code $s2}…
 */
class SendAgainServiceTest {
    private static final String CHAT = "!c:example.org";
    private static final String RESET = "read tcp: connection reset by peer";

    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private HttpServer server;
    private final List<String> puts = new CopyOnWriteArrayList<>();
    /** Every event's content sent, in order. */
    private final List<String> sentBodies = new CopyOnWriteArrayList<>();
    private volatile boolean failRedactions;
    private final AtomicInteger events = new AtomicInteger();

    @BeforeEach
    void fakeHomeserver() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/_matrix/media/v3/upload", ex -> answer(ex, "{\"content_uri\":\"mxc://s/up\"}"));
        server.createContext("/", ex -> {
            if ("PUT".equals(ex.getRequestMethod())) {
                String path = ex.getRequestURI().getPath();
                puts.add(path);
                String body = new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (path.contains("/send/")) sentBodies.add(body);
                if (failRedactions && path.contains("/redact/")) {
                    ex.sendResponseHeaders(500, -1);
                    ex.close();
                    return;
                }
            }
            boolean send = ex.getRequestURI().getPath().contains("/send/");
            answer(ex, "{\"event_id\":\"$" + (send ? "s" + events.incrementAndGet() : "redaction") + "\"}");
        });
        server.start();
    }

    private static void answer(com.sun.net.httpserver.HttpExchange ex, String json) throws java.io.IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ex.getResponseHeaders().add("Content-Type", "application/json");
        ex.sendResponseHeaders(200, b.length);
        try (OutputStream o = ex.getResponseBody()) {
            o.write(b);
        }
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    /** A Discord DM, its re-sends going at once. */
    private MatrixChatService chat() throws JsonProcessingException {
        MatrixChatService svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), "@me:example.org", "t");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"state":{"events":[
                  {"type":"m.bridge","state_key":"x","sender":"@discordbot:example.org","event_id":"$b","origin_server_ts":1,
                   "content":{"protocol":{"id":"discord"},"com.beeper.room_type":"dm"}}]}}}}}"""), false);
        SendAgain again = svc.sender().again();
        again.retrySeconds(0);
        again.settleSeconds(0);
        again.delays((ms, r) -> { if (ms == 0) r.run(); });
        return svc;
    }

    private static final AtomicInteger EVENTS = new AtomicInteger();

    private static String status(String target, String status, String error) {
        return "{\"type\":\"com.beeper.message_send_status\",\"event_id\":\"$st" + EVENTS.incrementAndGet()
                + "\",\"sender\":\"@discordbot:example.org\",\"origin_server_ts\":2,\"content\":{\"status\":\"" + status + "\","
                + "\"error\":\"" + error + "\",\"m.relates_to\":{\"rel_type\":\"m.reference\",\"event_id\":\"" + target + "\"}}}";
    }

    /** One sync bringing {@code events} to the chat, handed to the sender as the service does. */
    private static SyncProcessor.Result synced(MatrixChatService svc, String... events) throws JsonProcessingException {
        String sync = "{\"rooms\":{\"join\":{\"!c:example.org\":{\"timeline\":{\"events\":[" + String.join(",", events) + "]}}}}}";
        SyncProcessor.Result r;
        synchronized (svc.processor()) {
            r = svc.processor().process(MatrixClient.JSON.readTree(sync), true);
        }
        svc.sender().heard(r);
        return r;
    }

    private static SyncProcessor.Result heard(MatrixChatService svc, String target, String status, String error) throws JsonProcessingException {
        return synced(svc, status(target, status, error));
    }

    private static @Nullable Message mine(MatrixChatService svc, String id) {
        return Present.of(svc.processor().room(CHAT)).byId.get(id);
    }

    /** The bridge reconnects: what waited goes. */
    private static void connected(MatrixChatService svc) {
        svc.sender().again().ready(chat -> true);
        svc.sender().again().bridgesChanged();
    }

    /** A message a bridge refused only because it wasn't connected yet goes again, and the failed one is redacted. */
    @Test
    void aMessageTheBridgeWasntReadyForGoesAgainAndTheFailedOneIsRedacted() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        puts.clear();
        heard(svc, "$s1", "FAIL_PERMANENT", "user is not logged in and portal doesn't have webhook");
        assertEquals(2, puts.size(), puts.toString());
        assertTrue(puts.get(0).contains("/send/m.room.message/"), "sent again: " + puts);
        assertTrue(puts.get(1).contains("/redact/") && puts.get(1).contains("s1"), "the failed one redacted: " + puts);
        puts.clear();
        svc.sender().sendAgainWhenReady("$unknown", SendFailure.NOT_READY).get();
        assertTrue(puts.isEmpty(), "only what was sent from here");
    }

    /** A lost connection: the message waits as sending, and goes again once; the bridge's raw text never shows. */
    @Test
    void aTextTheNetworkWasntThereForWaitsThenGoesAgain() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().ready(chat -> false); // the bridge still reconnecting
        SyncProcessor.Result r = heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        Message m = Present.of(mine(svc, "$s1"));
        assertEquals(MessageStatus.SENDING, m.status(), "waiting for the connection, not failed");
        assertEquals("Esperando conexión…", m.sendNote());
        assertEquals(java.util.Set.of("$s1"), r.sendAgain.keySet());
    }

    /**
     * A file from the box keeps its retry (it had the "not logged in" one); one from the upload queue doesn't, as the
     * queue sends it again itself: the two would send it twice. Each is decided as it's sent, never taken back after.
     */
    @Test
    void aFileFromTheBoxGoesAgainAndOneFromTheQueueIsTheQueues(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        MatrixChatService svc = chat();
        java.nio.file.Path file = java.nio.file.Files.writeString(dir.resolve("a.txt"), "x");
        svc.core().statuses.heard("$s1", "SUCCESS"); // the network has both: each wait ends at once
        svc.core().statuses.heard("$s2", "SUCCESS");
        svc.sendFile(CHAT, file, null, app.unichat.service.SendAs.DOCUMENT, p -> { }).get();
        assertTrue(svc.sender().again().goesAgain("$s1", SendFailure.NOT_READY), "from the box");
        svc.sendQueuedFile(CHAT, file, null, app.unichat.service.SendAs.DOCUMENT, p -> { }).get();
        assertFalse(svc.sender().again().goesAgain("$s2", SendFailure.NOT_READY), "the queue's");
    }

    /** Deleted while it waited to go again: it never goes. */
    @Test
    void aMessageDeletedWhileItWaitsNeverGoes() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        svc.deleteMessage(CHAT, "$s1").get();
        puts.clear();
        connected(svc);
        assertTrue(puts.isEmpty(), "nothing sent: " + puts);
    }

    /** Edited while it waited: what goes is the edited text, and no edit of a message the network never had. */
    @Test
    void aMessageEditedWhileItWaitsGoesAsEdited() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        puts.clear();
        svc.editMessage(CHAT, "$s1", "hola, *qué tal*").get();
        assertTrue(puts.isEmpty(), "no m.replace: " + puts);
        connected(svc);
        JsonNode sent = MatrixClient.JSON.readTree(sentBodies.getLast());
        assertEquals("hola, *qué tal*", sent.path("body").asText());
        assertTrue(sent.path("formatted_body").asText().contains("<strong>"), sent.toString());
    }

    /** Its failure and its success in one sync (the bridge's own retry went at once): it never goes again. */
    @Test
    void aFailureAndASuccessInOneSyncSendNothingAgain() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        puts.clear();
        synced(svc, status("$s1", "FAIL_RETRIABLE", RESET), status("$s1", "SUCCESS", ""));
        assertTrue(puts.isEmpty(), "nothing sent: " + puts);
        assertEquals(MessageStatus.SENT, Present.of(mine(svc, "$s1")).status());
        assertTrue(svc.core().statuses.succeeded("$s1"), "whoever waits on it (a file from the box) hears it went");
    }

    /**
     * Edited while it waited, it had gone after all: the bridge brings the first text back as a new message of mine.
     * No second message with the edited text: the one the network has gets the edit.
     */
    @Test
    void anEditedMessageThatWentAnywayIsEditedNotSentTwice() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        svc.editMessage(CHAT, "$s1", "hola, qué tal").get();
        synced(svc, "{\"type\":\"m.room.message\",\"event_id\":\"$back\",\"sender\":\"@me:example.org\",\"origin_server_ts\":" + (System.currentTimeMillis() + 60_000) + ","
                + "\"content\":{\"msgtype\":\"m.text\",\"body\":\"hola\"}}");
        sentBodies.clear();
        connected(svc);
        assertEquals(1, sentBodies.size(), sentBodies.toString());
        JsonNode sent = MatrixClient.JSON.readTree(sentBodies.getFirst());
        assertEquals("$back", sent.path("m.relates_to").path("event_id").asText(), "an edit of the copy the network has");
        assertEquals("hola, qué tal", sent.path("m.new_content").path("body").asText());
    }

    /** A sticker's (or file's) caption edited while it waits goes with it. */
    @Test
    void aCaptionEditedWhileItWaitsGoesWithIt() throws Exception {
        MatrixChatService svc = chat();
        svc.sendSticker(CHAT, new MediaLibrary.Item(MediaLibrary.Kind.STICKER, "mxc://s/abc", "image/webp", 512, 512, null), null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        svc.editMessage(CHAT, "$s1", "mira esto").get();
        sentBodies.clear();
        connected(svc);
        JsonNode sent = MatrixClient.JSON.readTree(sentBodies.getLast());
        assertEquals("mira esto", sent.path("body").asText());
        assertEquals("mxc://s/abc", sent.path("url").asText(), "still the sticker");
    }

    /** Its success heard while it waited (the bridge's own retry went): it never goes. */
    @Test
    void aSuccessHeardWhileItWaitsTakesTheResendBack() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().ready(chat -> false);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        heard(svc, "$s1", "SUCCESS", "");
        puts.clear();
        connected(svc);
        assertTrue(puts.isEmpty(), "nothing sent: " + puts);
        assertEquals(MessageStatus.SENT, Present.of(mine(svc, "$s1")).status());
    }

    /** Given up (an hour, or the account logged out), it shows failed with why in the person's words. */
    @Test
    void oneGivenUpShowsFailedSayingWhy() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        svc.sender().again().loggedOut(chat -> true);
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        Message m = Present.of(mine(svc, "$s1"));
        assertEquals(MessageStatus.FAILED, m.status());
        assertEquals("No se pudo enviar: vuelve a iniciar sesión en Discord", m.sendNote());
    }

    /** Sent again, the old one leaves the chat even if our server didn't take its redaction: it isn't still going. */
    @Test
    void aFailedRedactionStillTakesTheOldOneOutOfTheChat() throws Exception {
        MatrixChatService svc = chat();
        svc.sendText(CHAT, "hola", null).get();
        failRedactions = true;
        heard(svc, "$s1", "FAIL_RETRIABLE", RESET);
        assertTrue(puts.stream().anyMatch(p -> p.contains("/redact/")), puts.toString());
        assertNull(mine(svc, "$s1"), "not left showing as sending");
    }
}
