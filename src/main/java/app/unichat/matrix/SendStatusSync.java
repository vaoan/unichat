package app.unichat.matrix;

import app.unichat.model.Message;
import app.unichat.model.Network;
import com.fasterxml.jackson.databind.JsonNode;

import java.util.function.BiPredicate;

import static app.unichat.matrix.SyncEvents.text;

/**
 * What the bridges say about our sends, as the sync brings it: their {@code com.beeper.message_send_status} on each of
 * our messages, and the notice they write when one couldn't go. Pure; {@link SyncProcessor}'s, under its lock.
 */
final class SendStatusSync {
    /** What a bridge says about a message it was given (matrix.message_status_events). */
    static final String SEND_STATUS = "com.beeper.message_send_status";

    /** Keeps an event whose target hasn't loaded yet, for when it does. */
    @FunctionalInterface
    interface Pending {
        void add(MatrixRoom room, String targetId, JsonNode ev);
    }

    private final Reactions reactions;

    SendStatusSync(Reactions reactions) { this.reactions = reactions; }

    /** Whether a failed event of ours goes again by itself (the sender knows it and has tries left for that failure). */
    private volatile BiPredicate<String, SendFailure> sendsAgain = (id, failure) -> false;

    void sendsAgain(BiPredicate<String, SendFailure> p) { this.sendsAgain = p; }

    /**
     * A message of ours the bridge couldn't pass on to the network shows as failed (the bridge's notice says why); one
     * that goes again by itself ({@link SendFailure#goesAgain}, {@link #sendsAgain}) shows as sending, waiting for the
     * connection; when it won't go again, failed with the reason in the person's words. A success undoes either.
     * A reaction the network refused comes off its message ({@link Reactions#heard}).
     * Nothing else changes: delivery and reading come from receipts.
     */
    void apply(MatrixRoom room, JsonNode ev, SyncProcessor.Result r, Pending pending) {
        JsonNode content = ev.path("content");
        String target = text(content.path("m.relates_to"), "event_id");
        if (target == null) return;
        String status = String.valueOf(text(content, "status"));
        r.sendStatuses.put(target, status);
        SendFailure failure = SendFailure.of(content);
        boolean again = failure != null && failure.goesAgain() && sendsAgain.test(target, failure);
        if (failure != null) r.sendErrors.put(target, content.path("error").asText("") + content.path("internal_error").asText(""));
        if (again) r.sendAgain.put(target, failure);
        // A success after the failure in the same sync (the bridge's own retry went): nothing goes again.
        if ("SUCCESS".equals(status)) r.sendAgain.remove(target);
        if (reactions.heard(room, target, failure, status, r)) return;
        Message t = room.byId.get(target);
        if (t == null) {
            pending.add(room, target, ev);
            return;
        }
        if (t.outgoing() && SendFailure.show(t, failure, status, again, room.chat.network())) r.messagesChanged.add(room.id);
    }

    /**
     * Whether {@code ev} is the bridge's notice for a message of {@code me} the network wasn't there for
     * ({@link SendFailure#networkNoticeText}), which the message's own note says instead. Only the chat's own bridge
     * writes it: mautrix-discord (v0.7.7 and v0.7.8) as the portal's main intent (its bot, or in a DM the other person's ghost, whose
     * notices only the bridge writes: a Discord message comes as m.text) with no relation, a thread's aside;
     * bridgev2 as its bot, in reply to the message. A relation must point at a message of mine; without one only the
     * bot's, or the ghost's in a DM where it is the only other member. Anyone else's notice (a ghost's in a group), or
     * the same words as text, stays.
     */
    static boolean hidden(MatrixRoom room, JsonNode ev, String me) {
        JsonNode content = ev.path("content");
        if (!"m.notice".equals(text(content, "msgtype")) || !SendFailure.networkNoticeText(text(content, "body"))) return false;
        Network net = room.chat.network();
        String sender = text(ev, "sender");
        if (sender == null || !net.isBridged() || Network.fromUserId(sender) != net) return false;
        JsonNode rel = content.path("m.relates_to");
        String about = text(rel.path("m.in_reply_to"), "event_id");
        if (about == null) return (rel.isMissingNode() || rel.isEmpty()) && (SyncEvents.isBot(sender) || onlyOtherIn(room, sender, me));
        Message m = room.byId.get(about);
        return m != null && m.outgoing() && me.equals(m.senderId());
    }

    /** Whether {@code ghost} is the one other person in {@code room} (a DM), bots aside. */
    private static boolean onlyOtherIn(MatrixRoom room, String ghost, String me) {
        if (room.chat.group()) return false;
        java.util.Set<String> others = new java.util.HashSet<>();
        room.membership.forEach((user, _) -> {
            if (!user.equals(me) && room.isActiveMember(user) && !SyncEvents.isBot(user)) others.add(user);
        });
        return others.equals(java.util.Set.of(ghost));
    }
}
