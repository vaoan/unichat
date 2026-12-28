package app.unichat.matrix;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Whether a room of a whole /sync, as it came, is a chat with a bridge's bot, before the model has read it: the people in
 * it besides oneself are all one's own bridges' bots ({@link SyncEvents#isOwnBot}), two at most, with no bridge info (a
 * portal, which a bot joins too) and not a space. The model's rule ({@code RoomFields.isBridgeBotRoom}) reads the room once taken in;
 * this one reads its events, so the first whole sync's download never keeps a login's messages ({@link SyncCache}).
 */
final class BotChatShape {
    private BotChatShape() {}

    /** {@code room}: one entry of {@code rooms.join}, {@code invite} or {@code leave}; {@code me}: the account's own id. */
    static boolean of(JsonNode room, String me) {
        Map<String, String> membership = new HashMap<>();
        Set<String> others = new LinkedHashSet<>();
        for (String section : new String[] {"state", "timeline", "invite_state"}) {
            for (JsonNode ev : room.path(section).path("events")) {
                String type = ev.path("type").asText("");
                if ("m.bridge".equals(type) || "uk.half-shot.bridge".equals(type)) return false;
                if ("m.room.create".equals(type) && "m.space".equals(ev.path("content").path("type").asText(""))) return false;
                if ("m.room.member".equals(type) && ev.hasNonNull("state_key")) {
                    membership.put(ev.path("state_key").asText(""), ev.path("content").path("membership").asText(""));
                }
                if ("invite_state".equals(section) && ev.hasNonNull("sender")) others.add(ev.path("sender").asText("")); // who invited
            }
        }
        membership.forEach((user, m) -> {
            if ("join".equals(m) || "invite".equals(m)) others.add(user);
        });
        for (JsonNode hero : room.path("summary").path("m.heroes")) {
            String m = membership.get(hero.asText(""));
            if (!"leave".equals(m) && !"ban".equals(m)) others.add(hero.asText(""));
        }
        others.remove(me);
        others.remove("");
        if (others.isEmpty() || !others.stream().allMatch(u -> SyncEvents.isOwnBot(u, me))) return false;
        JsonNode joined = room.path("summary").path("m.joined_member_count");
        int count = joined.isNumber() ? joined.asInt() + Math.max(0, room.path("summary").path("m.invited_member_count").asInt(0)) : others.size() + 1;
        return count <= 2;
    }
}
