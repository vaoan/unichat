package app.unichat.matrix;

import app.unichat.model.Message;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.util.Map;

import static app.unichat.matrix.SyncEvents.text;

/**
 * The reactions of a room: each m.reaction event on its message, taken off when it's redacted or when the bridge says
 * the network refused it (kept, it looked as if the other person had seen it). {@link SyncProcessor}'s, under its lock.
 */
final class Reactions {
    /** Applies what was kept waiting for an event that has come. */
    @FunctionalInterface
    interface Waiting {
        void apply(MatrixRoom room, String id, SyncProcessor.Result r);
    }

    private final String me;
    private final SendStatusSync.Pending pending;
    private final Waiting waiting;

    Reactions(String me, SendStatusSync.Pending pending, Waiting waiting) {
        this.me = me;
        this.pending = pending;
        this.waiting = waiting;
    }

    /** Whether {@code id} is a reaction already taken in, refused ones too. */
    static boolean known(MatrixRoom room, String id) {
        return room.reactionEvents.containsKey(id) || room.refusedReactions.containsKey(id);
    }

    void apply(MatrixRoom room, JsonNode ev, SyncProcessor.Result r) {
        JsonNode rel = ev.path("content").path("m.relates_to");
        String target = text(rel, "event_id");
        String key = text(rel, "key");
        String sender = text(ev, "sender");
        String id = text(ev, "event_id");
        // id and sender: processEvent lets through, and keeps pending, only events with both.
        if (target == null || key == null || id == null || sender == null || !"m.annotation".equals(text(rel, "rel_type"))) return;
        if (!add(room, id, new MatrixRoom.Reaction(target, key, sender), r)) return;
        Message t = room.byId.get(target);
        if (t == null) {
            pending.add(room, target, ev);
            return;
        }
        String shortcode = text(ev.path("content"), "com.beeper.reaction.shortcode");
        if (shortcode != null) t.setReactionName(key, shortcode);
        show(room, id, r);
    }

    /** Records a reaction we just sent so the sync echo is deduplicated and it can be removed later. */
    void register(MatrixRoom room, String id, String target, String key) {
        SyncProcessor.Result ignored = new SyncProcessor.Result();
        if (add(room, id, new MatrixRoom.Reaction(target, key, me), ignored)) show(room, id, ignored);
    }

    /** Takes the event in; false when the bridge already said the network refused it (its word can come first). */
    private boolean add(MatrixRoom room, String id, MatrixRoom.Reaction re, SyncProcessor.Result r) {
        if (room.refusedReactions.containsKey(id)) return false;
        room.reactionEvents.put(id, re);
        waiting.apply(room, id, r);
        return room.reactionEvents.containsKey(id);
    }

    private static void show(MatrixRoom room, String id, SyncProcessor.Result r) {
        MatrixRoom.Reaction re = room.reactionEvents.get(id);
        Message t = re == null ? null : room.byId.get(re.targetId());
        if (re == null || t == null) return;
        t.addReaction(re.key(), re.sender());
        r.messagesChanged.add(room.id);
    }

    /** Takes the reaction {@code id} off its message; false when it isn't one. */
    static boolean remove(MatrixRoom room, String id, SyncProcessor.Result r) {
        MatrixRoom.Reaction re = room.reactionEvents.remove(id);
        if (re == null) return false;
        Message t = room.byId.get(re.targetId());
        if (t != null && !room.reactionEvents.containsValue(re)) {
            t.removeReaction(re.key(), re.sender());
            r.messagesChanged.add(room.id);
        }
        return true;
    }

    /**
     * What the bridge says about {@code id}, if it's a reaction of mine (false otherwise): any failure takes it off, as
     * nothing sends a reaction again; a success after one (the bridge's own retry went) brings it back.
     */
    boolean heard(MatrixRoom room, String id, @Nullable SendFailure failure, String status, SyncProcessor.Result r) {
        MatrixRoom.Reaction re = room.reactionEvents.get(id);
        MatrixRoom.Refused refused = room.refusedReactions.get(id);
        if (re == null && refused == null) return false;
        if (re != null && failure != null && re.sender().equals(me)) {
            room.refusedReactions.put(id, new MatrixRoom.Refused(re, failure));
            remove(room, id, r);
        } else if (refused != null && "SUCCESS".equals(status)) {
            room.refusedReactions.remove(id);
            room.reactionEvents.put(id, refused.reaction());
            show(room, id, r);
        }
        return true;
    }

    /** Event id of my reaction {@code key} on {@code target}, or null. */
    @Nullable String own(MatrixRoom room, String target, String key) {
        MatrixRoom.Reaction wanted = new MatrixRoom.Reaction(target, key, me);
        for (Map.Entry<String, MatrixRoom.Reaction> e : room.reactionEvents.entrySet()) {
            if (e.getValue().equals(wanted)) return e.getKey();
        }
        return null;
    }

    /**
     * Forgets my refused reaction {@code key} on {@code target} and gives its event id, or null: before the same one is
     * sent again its event is redacted, as a server may take no second one like it (Synapse: M_DUPLICATE_ANNOTATION).
     */
    @Nullable String forgetRefused(MatrixRoom room, String target, String key) {
        MatrixRoom.Reaction wanted = new MatrixRoom.Reaction(target, key, me);
        for (Map.Entry<String, MatrixRoom.Refused> e : room.refusedReactions.entrySet()) {
            if (e.getValue().reaction().equals(wanted)) {
                String id = e.getKey();
                room.refusedReactions.remove(id);
                return id;
            }
        }
        return null;
    }
}
