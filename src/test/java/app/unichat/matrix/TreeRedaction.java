package app.unichat.matrix;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.Set;

/**
 * The redaction as it was on a tree, before the snapshot streamed (main at 66411ec3, {@code SyncCache.redact}), kept
 * word for word as what the streaming one must write ({@code SyncStreamTest}) and what ran the heap out ({@code SyncMemoryTest}).
 */
final class TreeRedaction {
    private TreeRedaction() {}

    static JsonNode redact(JsonNode fullSync, Set<String> botRoomIds) {
        if (!(fullSync instanceof ObjectNode root) || !(fullSync.path("rooms") instanceof ObjectNode rooms)) return fullSync;
        ObjectNode outRooms = null;
        for (String section : new String[]{"join", "invite", "leave"}) {
            if (!(rooms.path(section) instanceof ObjectNode sec)) continue;
            ObjectNode outSec = null;
            for (String id : botRoomIds) {
                if (!(sec.get(id) instanceof ObjectNode room)) continue;
                if (outSec == null) outSec = sec.objectNode().setAll(sec);
                ObjectNode copy = room.deepCopy();
                blank(copy.path("timeline").path("events"));
                blank(copy.path("state").path("events"));
                blank(copy.path("invite_state").path("events"));
                outSec.set(id, copy);
            }
            if (outSec == null) continue;
            if (outRooms == null) outRooms = rooms.objectNode().setAll(rooms);
            outRooms.set(section, outSec);
        }
        if (outRooms == null) return fullSync;
        ObjectNode out = root.objectNode().setAll(root);
        out.set("rooms", outRooms);
        return out;
    }

    /** Blanks message-type events (no state_key); state events keep their content so the room still resolves. */
    private static void blank(JsonNode events) {
        if (!events.isArray()) return;
        for (JsonNode ev : events) {
            if (!(ev instanceof ObjectNode o)) continue;
            if (o.has("state_key")) continue;
            o.set("content", MatrixClient.JSON.createObjectNode());
        }
    }
}
