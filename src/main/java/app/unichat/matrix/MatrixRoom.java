package app.unichat.matrix;

import app.unichat.model.Chat;
import app.unichat.model.Member;
import app.unichat.model.Message;
import app.unichat.service.ChatKeys;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Raw Matrix state of one room plus the live {@link Chat} and messages derived from it. Guarded by the processor's lock. */
final class MatrixRoom {
    /** One m.reaction event: who reacted with {@code key} to {@code targetId}. */
    record Reaction(String targetId, String key, String sender) {}

    final String id;
    final Chat chat;
    final List<Message> timeline = new ArrayList<>();
    final Map<String, Message> byId = new HashMap<>();
    /** userId -> membership (join, invite, leave, ban). */
    final Map<String, String> membership = new LinkedHashMap<>();
    /** Every user whose profile we have seen, including former members. */
    final Map<String, Member> members = new LinkedHashMap<>();
    /** reaction event id -> reaction. */
    final Map<String, Reaction> reactionEvents = new HashMap<>();
    /** My reactions the network refused, by event id: off their message, and their event again doesn't bring them back. */
    final Map<String, Refused> refusedReactions = new HashMap<>();

    /** A reaction of mine that didn't reach the network, and why. */
    record Refused(Reaction reaction, SendFailure why) {}

    /** Relation events (edits, reactions) whose target is not loaded yet, by target id; the last added for last. */
    final Map<String, List<JsonNode>> pending = new LinkedHashMap<>();
    /** Timestamp of the newest edit applied per message, so out-of-order edits don't win. */
    final Map<String, Long> editTs = new HashMap<>();

    @Nullable String name;
    @Nullable String avatar;
    @Nullable String topic;
    @Nullable String canonicalAlias;
    @Nullable String bridgeProtocol;
    /** Content of com.beeper.room_features (what the network supports), or null. */
    @Nullable JsonNode roomFeatures;
    /** {@code com.beeper.room_type} from bridgev2 bridge info: dm, group or space. */
    @Nullable String bridgeRoomType;
    /** {@code m.room.create} type m.space. */
    boolean space;
    /** {@code channel.id} of m.bridge ("__personal…" marks the bridge's folder space). */
    @Nullable String bridgeChannelId;
    /** {@code channel.fi.mau.receiver} of m.bridge: the login a split portal belongs to, or null. */
    @Nullable String bridgeReceiver;
    /** m.room.create was sent by a bridge bot. */
    boolean createdByBridge;
    /** m.space.child state: child room id → its order ("" when none), in arrival order. */
    final Map<String, String> spaceChildOrder = new LinkedHashMap<>();
    final java.util.Set<String> spaceParents = new java.util.LinkedHashSet<>();
    List<String> heroes = List.of();
    int joinedCount = -1;
    int invitedCount = -1;
    boolean directInvite;
    boolean invite;
    boolean markedUnreadStable;
    @Nullable Instant invitedAt;
    @Nullable String inviter;
    @Nullable String prevBatch;

    /**
     * The room's start is loaded (a history page came without an {@code end}, or empty): a later sync's
     * {@code prev_batch} points back into what's already here, so it no longer refills {@link #prevBatch}.
     */
    boolean atStart;

    /**
     * The chat's kept texts take the key its bridge state gives ({@link ChatKeys#texts}), the same on every server:
     * autosave moves what it kept under the room id there.
     */
    void keyTexts() {
        chat.setTextKey(ChatKeys.texts(bridgeProtocol, bridgeChannelId, bridgeReceiver, id));
    }

    /** History goes on while the server gave a point to read back from ({@code prev_batch}, then each page's {@code end}). */
    boolean hasOlder() { return prevBatch != null && !atStart; }

    /** Names in the last m.tag; null until one is heard. Only input for the preferences file (see {@link RoomPreferences}). */
    java.util.@Nullable Set<String> serverTags;
    /** Last reminder account data; {@link #reminderKnown} once heard, null when it's empty. */
    @Nullable Instant serverReminder;
    boolean reminderKnown;

    MatrixRoom(String id) {
        this.id = id;
        this.chat = new Chat(id);
    }

    /** In time order: a catch-up's older events come before what's already there, not after it. */
    void addInOrder(Message m) {
        int at = timeline.size();
        while (at > 0 && m.timestamp() != null && timeline.get(at - 1).timestamp() != null
                && timeline.get(at - 1).timestamp().isAfter(m.timestamp())) at--;
        timeline.add(at, m);
    }

    /**
     * A message of mine saying {@code body} (what {@code failedId} says) that came after it, or null: a send whose
     * answer the network lost may still have gone, and the bridge then brings it back as a new message of mine; sending
     * it again would show it twice.
     */
    @Nullable String broughtBack(String failedId, String body) {
        Message failed = byId.get(failedId);
        if (failed == null || body.isEmpty()) return null;
        int at = timeline.indexOf(failed);
        for (int i = at + 1; at >= 0 && i < timeline.size(); i++) {
            Message m = timeline.get(i);
            if (m.outgoing() && !m.id().startsWith(SyncProcessor.LOCAL_PREFIX) && m.type() == failed.type()
                    && m.body().equals(body)) return m.id();
        }
        return null;
    }

    boolean isActiveMember(String userId) {
        String m = membership.get(userId);
        return "join".equals(m) || "invite".equals(m);
    }
}
