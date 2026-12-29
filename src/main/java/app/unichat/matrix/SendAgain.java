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
import java.util.function.Supplier;

/**
 * Our events a bridge couldn't send yet ({@link SendFailure#goesAgain}: not connected, or no network), sent again by
 * themselves. A laptop changes networks all the time: going from the phone's hotspot to the Wi-Fi, Discord's bridge got
 * "connection reset" on its POST and the message stayed failed with Go's error on screen.
 *
 * <p>Each waits a pause (15, 30, 60 s, awake time), then, if its chat's bridge isn't connected again yet ({@link #ready},
 * from the bridges' live states), until it says it is; then a short settle ({@link #settleSeconds}), so whatever the
 * bridge catches up on comes first. A bridge refusing because it wasn't connected ("not logged in") never sent it, so
 * that goes up to {@link #MOST_TRIES} times; a lost connection may have lost only the answer: mautrix-discord v0.7.8
 * keeps no record of a send whose answer didn't come (it records the Discord id from the answer, and its random nonce
 * is never matched), so the message, if it went, comes back as a new message of mine only if the gateway or the
 * missed-message backfill brings it (DMs; channels have no missed backfill here). That check ({@link Wire#wentAnyway})
 * can't be sure, so a lost connection is sent again once only, and never in a chat where a copy wouldn't come back
 * ({@link #copiesComeBack}: a Discord channel), which fails saying it may have gone. Never after {@link #GIVE_UP_MS} since it was first sent
 * (wall time: a night asleep counts), nor for an account logged out: then it's failed for good, said in the person's
 * words. Each try keeps one transaction id, so our server takes a repeat whose answer was lost as the same event. Once
 * one goes, the failed one is redacted and leaves the chat. Not kept across restarts: what waited then shows failed.
 */
final class SendAgain {
    /** How it reaches the server; the sender's. */
    interface Wire {
        /** Sends again as {@code txn}; the new event's id, or null. */
        @Nullable String send(String chatId, String type, String txn, ObjectNode content) throws IOException;

        /** Takes the failed one away, from the server and from the chat. */
        void redact(String chatId, String eventId) throws IOException;

        /**
         * The event the network has if it went after all: {@code eventId} itself when the bridge said SUCCESS, or the
         * new message of mine saying {@code body} (as first sent) that the bridge brought back; null when it didn't.
         */
        @Nullable String wentAnyway(String chatId, String eventId, String body);

        /** It won't go again: failed for good, its account logged out or no connection. */
        void gaveUp(String chatId, String eventId, boolean loggedOut);
    }

    /** Runs something later; the default on {@code io} after a delay (awake time), tests' at once. */
    @FunctionalInterface
    interface Delays {
        void after(long millis, Runnable r);
    }

    /**
     * One event sent from here: {@code content} is what it says (it can't be edited while it waits: the edit would race
     * the try, so the menu doesn't offer it); {@code sentAt} is when its first try went (wall time), {@code txn} the
     * transaction id of the try waiting to go, {@code pause} how many pauses it waited.
     */
    private record Sent(String chatId, String type, ObjectNode content, int tries, long sentAt, String txn, int pause) {
        Sent waitingAs(String newTxn, int newPause) { return new Sent(chatId, type, content, tries, sentAt, newTxn, newPause); }

        /** The event a try sent. */
        Sent wentAs() { return new Sent(chatId, type, content, tries + 1, sentAt, "", 0); }
    }

    private static final int REMEMBERED = 200;
    /** Sends for a bridge that wasn't connected; one for a lost connection, which may have gone. */
    static final int MOST_TRIES = 3;
    /** A message an hour old is no longer what the person meant to say now: it fails instead of going. */
    static final long GIVE_UP_MS = 60 * 60_000;

    private final Wire wire;
    private final Supplier<String> txnIds;
    private final Map<String, Sent> recent = Collections.synchronizedMap(BoundedMap.byAge(REMEMBERED));
    /** Waiting for its pause, its bridge or its settle: never two sends of one event. */
    private final Map<String, Sent> waiting = new ConcurrentHashMap<>();
    /** Being sent right now: a delete meanwhile takes back what it becomes. */
    private final Map<String, Sent> inFlight = new ConcurrentHashMap<>();
    /** Of those, the ones whose pause is over: they go as soon as their bridge is connected. */
    private final Set<String> parked = ConcurrentHashMap.newKeySet();
    /** Seconds before each try again: a bridge that restarts with Unichat connects within seconds. Tests pass zeros. */
    private volatile List<Long> retrySeconds = List.of(15L, 30L, 60L);
    private volatile long settleSeconds = 10;
    private volatile Delays delays;
    private volatile LongSupplier wallClock = System::currentTimeMillis;
    /** Whether a chat's bridge is connected (no account of it reconnecting); everything is, until the live states say. */
    private volatile Predicate<String> ready = chatId -> true;
    /** Whether a copy that went with only its answer lost would come back to be seen in a chat ({@link #copiesComeBack}). */
    private volatile Predicate<String> seesCopies = chatId -> true;
    /** Whether a chat's bridge account was logged out: only the person can bring it back. */
    private volatile Predicate<String> loggedOut = chatId -> false;
    private final Runnable changed = this::bridgesChanged;
    private volatile @Nullable BridgeStates following;

    SendAgain(Wire wire, Executor io, Supplier<String> txnIds) {
        this.wire = wire;
        this.txnIds = txnIds;
        this.delays = (ms, r) -> { var _ = CompletableFuture.runAsync(r, CompletableFuture.delayedExecutor(ms, TimeUnit.MILLISECONDS, io)); };
    }

    void delays(Delays d) { this.delays = d; }

    void retrySeconds(long... seconds) { this.retrySeconds = java.util.Arrays.stream(seconds).boxed().toList(); }

    void settleSeconds(long s) { this.settleSeconds = s; }

    /** The wall clock the hour is counted on (milliseconds). */
    void clock(LongSupplier c) { this.wallClock = c; }

    void ready(Predicate<String> r) { this.ready = r; }

    void loggedOut(Predicate<String> l) { this.loggedOut = l; }

    void seesCopies(Predicate<String> p) { this.seesCopies = p; }

    /**
     * Whether a message of mine that went, with only its answer lost, comes back to be seen in a chat of {@code network}:
     * mautrix-discord keeps no record of such a send and brings a DM's missed messages back, never a channel's. Where it
     * wouldn't, a lost connection isn't sent again (it would go twice): it fails, saying it may have gone.
     */
    static boolean copiesComeBack(app.unichat.model.Network network, boolean group) {
        return network != app.unichat.model.Network.DISCORD || !group;
    }

    /**
     * Follows the bridges' live reports: a chat's bridge is ready when none of its accounts is reconnecting
     * ({@link BridgeStates#troubledSince}), logged out when one needs a new login and none is connected, and each report
     * may let what waits go. {@code bridgeOf}: a chat's bridge, or null.
     */
    void follow(@Nullable BridgeStates states, Function<String, @Nullable String> bridgeOf) {
        unfollow();
        if (states == null) return;
        following = states;
        ready(chatId -> {
            String bridge = bridgeOf.apply(chatId);
            return bridge == null || states.troubledSince(bridge) < 0;
        });
        loggedOut(chatId -> {
            String bridge = bridgeOf.apply(chatId);
            if (bridge == null) return false;
            List<BridgeStates.State> accounts = states.accounts(bridge);
            return accounts.stream().anyMatch(a -> BridgeStates.NEEDS_LOGIN.contains(a.event()))
                    && accounts.stream().noneMatch(a -> "CONNECTED".equals(a.event()));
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
        recent.put(eventId, new Sent(chatId, type, content.deepCopy(), 0, wallClock.getAsLong(), "", 0));
    }

    /**
     * {@code eventId} was edited to {@code newContent} (an m.replace's {@code m.new_content}) before any failure of it was
     * heard: if it goes again, it goes as edited, its relations (a reply) kept. One waiting or going isn't edited at all:
     * false, and nothing changes (looked at and kept under one lock, so a failure heard meanwhile can't come between).
     */
    synchronized boolean edited(String eventId, ObjectNode newContent) {
        if (pending(eventId)) return false;
        Sent s = recent.get(eventId);
        if (s == null) return true;
        ObjectNode now = s.content().deepCopy();
        for (String field : List.of("msgtype", "body", "format", "formatted_body")) {
            if (newContent.has(field)) now.set(field, newContent.get(field).deepCopy());
            else now.remove(field);
        }
        recent.put(eventId, new Sent(s.chatId(), s.type(), now, s.tries(), s.sentAt(), s.txn(), s.pause()));
        return true;
    }

    /** Never again: deleted, or it went (its bridge said SUCCESS). One being sent has its copy taken back when it's done. */
    synchronized void cancel(String eventId) {
        waiting.remove(eventId);
        parked.remove(eventId);
        recent.remove(eventId);
        inFlight.remove(eventId);
    }

    /** Whether {@code eventId} waits to go again or is being sent: it can't be edited now, only deleted. */
    synchronized boolean pending(String eventId) {
        return waiting.containsKey(eventId) || inFlight.containsKey(eventId);
    }

    /** Out of the waiting ones into those being sent, unless taken back meanwhile. */
    private synchronized @Nullable Sent takeToSend(String eventId) {
        Sent s = waiting.remove(eventId);
        if (s != null) inFlight.put(eventId, s);
        return s;
    }

    /** Done sending: still wanted, or null if it was deleted meanwhile. */
    private synchronized @Nullable Sent sentOut(String eventId) {
        return inFlight.remove(eventId);
    }

    private static int mostTries(SendFailure why) {
        return why == SendFailure.NOT_READY ? MOST_TRIES : 1;
    }

    private boolean tooOld(Sent s) {
        return wallClock.getAsLong() - s.sentAt() >= GIVE_UP_MS;
    }

    /** Whether {@code eventId}, failed for {@code why}, will go again by itself: one of ours with tries left, or already waiting. */
    boolean goesAgain(String eventId, SendFailure why) {
        if (waiting.containsKey(eventId)) return true;
        Sent s = recent.get(eventId);
        return s != null && s.tries() < mostTries(why) && !tooOld(s) && (why != SendFailure.NETWORK || seesCopies.test(s.chatId()));
    }

    /** {@code eventId} failed for now: it goes again after its pause, once its bridge is connected. Completes when it's settled or parked. */
    CompletableFuture<Void> sendAgainWhenReady(String eventId, SendFailure why) {
        Sent s = startWaiting(eventId, why);
        if (s == null) return CompletableFuture.completedFuture(null);
        long left = Math.max(0, GIVE_UP_MS - (wallClock.getAsLong() - s.sentAt()));
        // Awake time: after a night asleep it comes late, but each try reads the wall clock first.
        delays.after(Math.max(1, left), () -> giveUp(eventId, false));
        return pauseThenTry(eventId, s.pause());
    }

    /** From those sent into those waiting, in one step: a delete can't land between the two. */
    private synchronized @Nullable Sent startWaiting(String eventId, SendFailure why) {
        if (waiting.containsKey(eventId) || inFlight.containsKey(eventId) || !goesAgain(eventId, why)) return null;
        Sent was = recent.remove(eventId);
        if (was == null) return null;
        Sent s = was.waitingAs(txnIds.get(), was.tries());
        waiting.put(eventId, s);
        return s;
    }

    /** A try our server refused waits again, the same transaction id, in one step; null if it was deleted meanwhile. */
    private synchronized @Nullable Sent backToWaiting(String eventId) {
        Sent now = inFlight.remove(eventId);
        if (now == null) return null;
        Sent next = now.waitingAs(now.txn(), now.pause() + 1);
        waiting.put(eventId, next);
        return next;
    }

    private CompletableFuture<Void> pauseThenTry(String eventId, int pause) {
        List<Long> pauses = retrySeconds;
        long wait = pauses.get(Math.min(pause, pauses.size() - 1));
        CompletableFuture<Void> done = new CompletableFuture<>();
        delays.after(TimeUnit.SECONDS.toMillis(wait), () -> {
            try {
                if (!waiting.containsKey(eventId)) return;
                parked.add(eventId);
                attempt(eventId);
            } finally {
                done.complete(null);
            }
        });
        return done;
    }

    /** The bridges' states changed: what waited for its bridge goes if that one is connected now. */
    void bridgesChanged() {
        for (String id : List.copyOf(parked)) delays.after(0, () -> attempt(id));
    }

    /** Whatever still waits once the hour is over, or with its account logged out, fails for good. */
    private void giveUp(String eventId, boolean loggedOutNow) {
        Sent s = waiting.remove(eventId);
        parked.remove(eventId);
        if (s == null) return;
        System.err.println("Gave up sending again after " + s.tries() + " tries: " + (loggedOutNow ? "logged out" : "no connection"));
        wire.gaveUp(s.chatId(), eventId, loggedOutNow);
    }

    private void attempt(String eventId) {
        Sent s = waiting.get(eventId);
        if (s == null || !parked.contains(eventId)) return;
        if (tooOld(s)) {
            giveUp(eventId, false);
            return;
        }
        if (loggedOut.test(s.chatId())) {
            giveUp(eventId, true);
            return;
        }
        if (!ready.test(s.chatId())) return; // parked until its bridge says it's connected
        // Only the one that takes it out goes on: a state change and the pause's end may come together.
        if (!parked.remove(eventId)) return;
        delays.after(TimeUnit.SECONDS.toMillis(settleSeconds), () -> deliver(eventId));
    }

    /**
     * After the settle: sends it again, unless it went meanwhile or was taken back (deleted, its success heard).
     */
    private void deliver(String eventId) {
        Sent s = takeToSend(eventId);
        if (s == null) return;
        String went;
        boolean ours = false;
        try {
            went = wire.wentAnyway(s.chatId(), eventId, s.content().path("body").asText(""));
            if (went == null) {
                went = wire.send(s.chatId(), s.type(), s.txn(), s.content());
                ours = true;
                if (went != null) recent.put(went, s.wentAs());
                System.err.println("Sent again once the bridge could (try " + (s.tries() + 1) + ")");
            } else {
                System.err.println("Not sent again: it went after all");
            }
        } catch (IOException | RuntimeException e) {
            // Our own server didn't take it: the next pause, the same transaction id (a repeat is the same event).
            System.err.println("Sending again failed: " + e);
            Sent next = backToWaiting(eventId);
            if (next == null) return; // deleted meanwhile: it stays gone
            var _ = pauseThenTry(eventId, next.pause());
            return;
        }
        settle(eventId, s.chatId(), sentOut(eventId) != null, went, ours);
    }

    /** After a try: the failed one taken away, or, deleted meanwhile, the copy we just sent taken back too. */
    private void settle(String eventId, String chatId, boolean stillWanted, @Nullable String went, boolean ours) {
        if (!stillWanted) {
            // Deleted while it went: the copy we sent goes too; one the network had by itself is the person's to delete.
            if (went != null && ours) quietly(() -> wire.redact(chatId, went), "Taking back what went");
            return;
        }
        if (went == null) {
            // Our server took it without saying as what: nothing to tidy, and it shouldn't look still going.
            wire.gaveUp(chatId, eventId, false);
            return;
        }
        if (!eventId.equals(went)) quietly(() -> wire.redact(chatId, eventId), "Redacting the one that failed");
    }

    @FunctionalInterface
    private interface Step {
        void run() throws IOException;
    }

    private static void quietly(Step step, String what) {
        try {
            step.run();
        } catch (IOException | RuntimeException e) {
            System.err.println(what + " failed: " + e);
        }
    }
}
