package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * A reaction the network refused (LinkedIn's 422) goes from the message and the person is told: it stayed there as if
 * the other person had seen it. Whatever order the bridge's word, the reaction and its message come in.
 */
class RefusedReactionTest {
    private static final String ME = "@me:example.org";
    private static final String CHAT = "!c:example.org";
    private static final AtomicInteger EVENTS = new AtomicInteger();

    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private HttpServer server;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private MatrixChatService svc;

    @BeforeEach
    void aLinkedinChatOnAFakeHomeserver() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", ex -> {
            ex.getRequestBody().readAllBytes();
            if ("PUT".equals(ex.getRequestMethod())) puts.add(ex.getRequestURI().getPath());
            // The reactions sent are $r, then $r2.
            String id = puts.stream().filter(p -> p.contains("/send/m.reaction/")).count() > 1 ? "$r2" : "$r";
            byte[] b = ("{\"event_id\":\"" + id + "\"}").getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("Content-Type", "application/json");
            ex.sendResponseHeaders(200, b.length);
            try (OutputStream o = ex.getResponseBody()) {
                o.write(b);
            }
        });
        server.start();
        svc = new MatrixChatService("http://127.0.0.1:" + server.getAddress().getPort(), ME, "t");
        svc.processor().process(MatrixClient.JSON.readTree("""
                {"rooms":{"join":{"!c:example.org":{"state":{"events":[
                  {"type":"m.bridge","state_key":"x","sender":"@linkedinbot:example.org","event_id":"$b","origin_server_ts":1,
                   "content":{"protocol":{"id":"linkedin"},"com.beeper.room_type":"dm"}}]}}}}}"""), false);
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private static String message() {
        return """
                {"type":"m.room.message","event_id":"$m","sender":"@linkedin_1:example.org","origin_server_ts":1,
                 "content":{"msgtype":"m.text","body":"hola"}}""";
    }

    private static String reaction(String id, String sender) {
        return """
                {"type":"m.reaction","event_id":"%s","sender":"%s","origin_server_ts":2,
                 "content":{"m.relates_to":{"rel_type":"m.annotation","event_id":"$m","key":"👍"}}}""".formatted(id, sender);
    }

    private static String status(String status) {
        return """
                {"type":"com.beeper.message_send_status","event_id":"$st%s","sender":"@linkedinbot:example.org","origin_server_ts":3,
                 "content":{"status":"%s","error":"unexpected status code 422",
                 "m.relates_to":{"rel_type":"m.reference","event_id":"$r"}}}""".formatted(Integer.toString(EVENTS.incrementAndGet()), status);
    }

    /** The paths of what was sent, in order. */
    private final List<String> puts = new java.util.concurrent.CopyOnWriteArrayList<>();

    private SyncProcessor.Result sync(String... events) throws JsonProcessingException {
        SyncProcessor.Result r;
        synchronized (svc.processor()) {
            r = svc.processor().process(MatrixClient.JSON.readTree("{\"rooms\":{\"join\":{\"" + CHAT + "\":{\"timeline\":{\"events\":["
                    + String.join(",", events) + "]}}}}}"), true);
        }
        svc.sender().heard(r);
        return r;
    }

    private Map<String, Set<String>> reactions() {
        return Present.of(Present.of(svc.processor().room(CHAT)).byId.get("$m")).reactions();
    }

    @Test
    void aRefusedReactionGoesFromTheMessage() throws Exception {
        sync(message(), reaction("$r", ME));
        assertEquals(Set.of(ME), reactions().get("👍"));
        SyncProcessor.Result r = sync(status("FAIL_PERMANENT"));
        assertEquals(Map.of(), reactions());
        assertEquals(Set.of(CHAT), r.messagesChanged, "the chat on screen is drawn again");
    }

    @Test
    void itStaysGoneWhateverComesFirst() throws Exception {
        sync(status("FAIL_PERMANENT"), reaction("$r", ME), message()); // as older history loads: backwards
        assertEquals(Map.of(), reactions());
        sync(reaction("$r", ME));
        assertEquals(Map.of(), reactions(), "its event again doesn't bring it back");
    }

    @Test
    void theSameReactionFromTheOtherPersonStays() throws Exception {
        String other = "@linkedin_1:example.org";
        sync(message(), reaction("$o", other), reaction("$r", ME), status("FAIL_PERMANENT"));
        assertEquals(Map.of("👍", Set.of(other)), reactions());
    }

    @Test
    void aFailureTheBridgesOwnRetryMadeGoodBringsItBack() throws Exception {
        sync(message(), reaction("$r", ME), status("FAIL_RETRIABLE"));
        assertEquals(Map.of(), reactions());
        sync(status("SUCCESS"));
        assertEquals(Set.of(ME), reactions().get("👍"));
    }

    @Test
    void whoeverReactedHearsItWasRefused() throws Exception {
        sync(message());
        CompletableFuture<Void> reacted = svc.toggleReaction(CHAT, "$m", "👍");
        sync(status("FAIL_PERMANENT"));
        Exception e = assertThrows(ExecutionException.class, reacted::get);
        assertEquals(I18n.t("message.reactionRefused", Network.LINKEDIN.displayName()), app.unichat.support.Errors.shown(e));
        assertEquals(Map.of(), reactions(), "refused before or after our own send came back");
    }

    /** The network never saw it: saying it refused it would be wrong. */
    @Test
    void aLostConnectionIsSaidAsOneNotAsARefusal() throws Exception {
        sync(message());
        CompletableFuture<Void> reacted = svc.toggleReaction(CHAT, "$m", "👍");
        sync(status("FAIL_RETRIABLE"));
        Exception e = assertThrows(ExecutionException.class, reacted::get);
        assertEquals(I18n.t("send.failedNoConnection", Network.LINKEDIN.displayName()), app.unichat.support.Errors.shown(e));
    }

    @Test
    void oneTakenOffBeforeItWasRefusedSaysNothing() throws Exception {
        sync(message());
        CompletableFuture<Void> shown = new CompletableFuture<>();
        svc.addListener(new app.unichat.service.ChatService.Listener() {
            @Override public void messagesChanged(String chatId) { shown.complete(null); }
        });
        CompletableFuture<Void> reacted = svc.toggleReaction(CHAT, "$m", "👍");
        shown.get(); // on the message, the network's word still to come
        svc.processor().redact(Present.of(svc.processor().room(CHAT)), "$r", new SyncProcessor.Result());
        sync(status("FAIL_PERMANENT"));
        reacted.get();
        assertEquals(Map.of(), reactions());
    }

    /** The refused event still stands on our server, and some (Synapse) take no second one like it. */
    @Test
    void reactingAgainFirstTakesTheRefusedOneOffTheServer() throws Exception {
        sync(message());
        sync(status("FAIL_PERMANENT"), status("SUCCESS").replace("\"$r\"", "\"$r2\"")); // the first refused, the second taken
        assertThrows(ExecutionException.class, svc.toggleReaction(CHAT, "$m", "👍")::get);
        svc.toggleReaction(CHAT, "$m", "👍").get();
        List<String> sent = puts.stream().filter(p -> p.contains("/redact/") || p.contains("/send/m.reaction/"))
                .map(p -> p.contains("/redact/") ? "redact" : "react").toList();
        assertEquals(List.of("react", "redact", "react"), sent);
        assertEquals(Set.of(ME), reactions().get("👍"));
    }

    @Test
    void aReactionTheNetworkTookIsDoneAndComesOffAtOnce() throws Exception {
        sync(message());
        CompletableFuture<Void> reacted = svc.toggleReaction(CHAT, "$m", "👍");
        sync(status("SUCCESS"));
        reacted.get();
        assertEquals(Set.of(ME), reactions().get("👍"));
        svc.toggleReaction(CHAT, "$m", "👍").get();
        assertFalse(reactions().containsKey("👍"));
        assertEquals(List.of(), List.copyOf(reactions().keySet()));
    }
}
