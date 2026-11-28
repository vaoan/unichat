package app.unichat.matrix;

import app.unichat.bridge.BridgeStates;
import app.unichat.support.BoundedMap;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

/**
 * Our events a bridge couldn't send yet ({@link SendFailure#goesAgain}: not connected, or no network), sent again by
 * themselves. A laptop changes networks all the time: going from the phone's hotspot to the Wi-Fi, Discord's bridge got
 * "connection reset" on its POST and the message stayed failed with Go's error on screen. Each waits a pause (15, 30,
 * 60 s), then, if its chat's bridge isn't connected again yet ({@link #ready}, from the bridges' live states), until it
 * says it is. At most {@link #MOST_TRIES} sends, never after {@link #GIVE_UP_MS}: then it's failed for good, said in the
 * person's words. Once one goes, the failed one is redacted and leaves the chat; one the bridge brought back anyway (its
 * answer was lost, not the message) is only redacted, never sent twice.
 */
final class SendAgain {
    /** How it reaches the server; the sender's. */
    interface Wire {
        /** Sends again; the new event's id, or null. */
        @Nullable String send(String chatId, String type, ObjectNode content) throws IOException;

        void redact(String chatId, String eventId) throws IOException;

        /** Whether a message of mine like it came after it: it went anyway. */
        boolean wentAnyway(String chatId, String eventId);

        /** It won't go again: failed for good. */
        void gaveUp(String chatId, String eventId);
    }

    /** One event sent from here; {@code since} is when its first try went (awake time). */
    private record Sent(String chatId, String type, ObjectNode content, int tries, long since) {}

    private static final int REMEMBERED = 200;
    static final int MOST_TRIES = 3;
    /** A message an hour old is no longer what the person meant to say now: it fails instead of going. */
    static final long GIVE_UP_MS = 60 * 60_000;

    private final Wire wire;
    private final Executor io;
    private final Map<String, Sent> recent = Collections.synchronizedMap(BoundedMap.byAge(REMEMBERED));
    /** Waiting for its pause or its bridge: never two sends of one event. */
    private final Map<String, Sent> waiting = new ConcurrentHashMap<>();
    /** Of those, the ones whose pause is over: they go as soon as their bridge is connected. */
    private final Set<String> parked = ConcurrentHashMap.newKeySet();
    /** Seconds before each try again: a bridge that restarts with Unichat connects within seconds. Tests pass zeros. */
    private long[] retrySeconds = {15, 30, 60};
    private LongSupplier clock = BridgeStates::now;
    /** Whether a chat's bridge is connected (no account of it reconnecting); everything is, until the live states say. */
    private Predicate<String> ready = chatId -> true;

    SendAgain(Wire wire, Executor io) {
        this.wire = wire;
        this.io = io;
    }

    void retrySeconds(long... seconds) { this.retrySeconds = seconds.clone(); }

    void clock(LongSupplier c) { this.clock = c; }

    void ready(Predicate<String> r) { this.ready = r; }

    private final Runnable changed = this::bridgesChanged;
    private @Nullable BridgeStates following;

    /**
     * Follows the bridges' live reports: a chat's bridge is ready when none of its accounts is reconnecting
     * ({@link BridgeStates#troubledSince}), and each report may let what waits go. {@code bridgeOf}: a chat's bridge, or null.
     */
    void follow(@Nullable BridgeStates states, Function<String, @Nullable String> bridgeOf) {
        unfollow();
        if (states == null) return;
        following = states;
        ready(chatId -> {
            String bridge = bridgeOf.apply(chatId);
            return bridge == null || states.troubledSince(bridge) < 0;
        });
        states.addListener(changed);
    }

    void unfollow() {
        BridgeStates s = following;
        if (s != null) s.removeListener(changed);
        following = null;
    }

    /** An event just sent, which may need to go again. */
    void sent(String eventId, String chatId, String type, ObjectNode content) {
        recent.put(eventId, new Sent(chatId, type, content.deepCopy(), 0, clock.getAsLong()));
    }

    /** Not this one: whoever sent it tries again its own way (a file of the upload queue). */
    void forget(String eventId) {
        recent.remove(eventId);
    }

    /** Whether {@code eventId} will go again by itself: one of ours with tries left, or already waiting. */
    boolean goesAgain(String eventId) {
        if (waiting.containsKey(eventId)) return true;
        Sent s = recent.get(eventId);
        return s != null && s.tries() < MOST_TRIES && clock.getAsLong() - s.since() < GIVE_UP_MS;
    }

    /** {@code eventId} failed for now: it goes again after its pause, once its bridge is connected. Completes when it's settled or parked. */
    CompletableFuture<Void> sendAgainWhenReady(String eventId) {
        if (waiting.containsKey(eventId)) return CompletableFuture.completedFuture(null);
        Sent s = recent.remove(eventId);
        if (s == null || s.tries() >= MOST_TRIES) return CompletableFuture.completedFuture(null);
        waiting.put(eventId, s);
        long left = Math.max(0, GIVE_UP_MS - (clock.getAsLong() - s.since()));
        var _ = CompletableFuture.runAsync(() -> giveUp(eventId), CompletableFuture.delayedExecutor(left, TimeUnit.MILLISECONDS, io));
        long wait = retrySeconds[Math.min(s.tries(), retrySeconds.length - 1)];
        return CompletableFuture.runAsync(() -> {
            parked.add(eventId);
            attempt(eventId);
        }, CompletableFuture.delayedExecutor(wait, TimeUnit.SECONDS, io));
    }

    /** The bridges' states changed: what waited for its bridge goes if that one is connected now. */
    void bridgesChanged() {
        for (String id : List.copyOf(parked)) io.execute(() -> attempt(id));
    }

    /** Whatever still waits once the hour is over fails for good. */
    private void giveUp(String eventId) {
        Sent s = waiting.remove(eventId);
        parked.remove(eventId);
        if (s == null) return;
        System.err.println("Gave up sending again after " + s.tries() + " tries: no connection");
        wire.gaveUp(s.chatId(), eventId);
    }

    private void attempt(String eventId) {
        Sent s = waiting.get(eventId);
        if (s == null || !parked.contains(eventId)) return;
        if (clock.getAsLong() - s.since() >= GIVE_UP_MS) {
            giveUp(eventId);
            return;
        }
        if (!ready.test(s.chatId())) return; // parked until its bridge says it's connected
        // Only the one that takes it out sends: a state change and the pause's end may come together.
        if (!parked.remove(eventId) || waiting.remove(eventId) == null) return;
        try {
            if (wire.wentAnyway(s.chatId(), eventId)) {
                System.err.println("Not sent again: the bridge brought it back, it went");
            } else {
                String again = wire.send(s.chatId(), s.type(), s.content());
                if (again != null) recent.put(again, new Sent(s.chatId(), s.type(), s.content(), s.tries() + 1, s.since()));
                System.err.println("Sent again once the bridge could (try " + (s.tries() + 1) + ")");
            }
        } catch (IOException | RuntimeException e) {
            // Our own server didn't take it: it waits again for the next change of the bridges, within the hour.
            System.err.println("Sending again failed: " + e);
            waiting.put(eventId, s);
            parked.add(eventId);
            return;
        }
        try {
            wire.redact(s.chatId(), eventId);
        } catch (IOException | RuntimeException e) {
            System.err.println("Redacting the one that failed failed: " + e);
        }
    }
}
