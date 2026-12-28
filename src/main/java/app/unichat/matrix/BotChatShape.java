package app.unichat.matrix;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Whether a room of a whole /sync, as it came, is a chat with a bridge's bot, before the model has read it: the model's
 * rule ({@link SyncEvents#isBotChat}) over what the room's own events say, read as {@code SyncProcessor} and
 * {@code RoomFields} read them (members and heroes, a space's create event, a bridge's own info, the summary's counts),
 * so the first whole sync's download never keeps a login's messages ({@link SyncCache}).
 */
final class BotChatShape {
    private BotChatShape() {}

    /** {@code room}: one entry of {@code rooms.join}, {@code invite} or {@code leave}; {@code me}: the account's own id. */
    static boolean of(JsonNode room, String me) {
        Map<String, String> membership = new HashMap<>();
        boolean space = false;
        boolean bridged = false;
        for (String section : new String[] {"state", "timeline", "invite_state"}) {
            for (JsonNode ev : room.path(section).path("events")) {
                String type = ev.path("type").asText("");
                JsonNode c = ev.path("content");
                switch (type) {
                    case "m.room.create" -> space |= "m.space".equals(c.path("type").asText(""));
                    case "m.bridge", "uk.half-shot.bridge" -> bridged |= SyncEvents.bridgeSpeaksFor(ev.path("sender").asText(null),
                            c.path("protocol").path("id").asText(null), me);
                    case "m.room.member" -> {
                        String key = ev.path("state_key").asText("");
                        if (ev.hasNonNull("state_key")) membership.put(key, c.path("membership").asText(""));
                        // An invite says only oneself: who sent it is the other one (the model has no member but oneself
                        // yet, so on disk this is the stricter of the two).
                        if ("invite_state".equals(section) && key.equals(me)) membership.putIfAbsent(ev.path("sender").asText(""), "join");
                    }
                    default -> { }
                }
            }
        }
        Set<String> others = new LinkedHashSet<>();
        membership.forEach((user, m) -> {
            if (!user.equals(me) && ("join".equals(m) || "invite".equals(m))) others.add(user);
        });
        for (JsonNode hero : room.path("summary").path("m.heroes")) {
            String u = hero.asText("");
            String m = membership.get(u);
            if (!u.isEmpty() && !u.equals(me) && !"leave".equals(m) && !"ban".equals(m)) others.add(u);
        }
        return SyncEvents.isBotChat(space, bridged, others, members(room, membership, others), me);
    }

    /** As {@code RoomFields.memberCount}: the summary's counts, else those joined or invited, at least the heroes and oneself. */
    private static int members(JsonNode room, Map<String, String> membership, Set<String> others) {
        JsonNode summary = room.path("summary");
        if (summary.path("m.joined_member_count").isNumber()) {
            return summary.path("m.joined_member_count").asInt() + Math.max(0, summary.path("m.invited_member_count").asInt(0));
        }
        int n = 0;
        for (String m : membership.values()) if ("join".equals(m) || "invite".equals(m)) n++;
        return Math.max(n, others.size() + 1);
    }
}
