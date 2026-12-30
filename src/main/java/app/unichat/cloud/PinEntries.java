package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The pinned messages ({@code pinned-messages.json}: each chat's key → its pins) as entries of the vault's pins part
 * ({@link EntriesPart}): one per chat and message, the message known as every computer knows it (when it was sent and what
 * it said; its id only when the time isn't known, as {@code service/PinnedMessages.same} does), so a pin made on one
 * computer and one taken away on the other both stand. Taken back in whole, each chat's pins newest first.
 */
final class PinEntries {
    private PinEntries() {}

    static final String TAG = "p";
    /** Pins per chat, as {@code PinnedMessages.MAX_PER_CHAT}: the oldest go past it. */
    static final int MAX_PER_CHAT = 50;
    private static final ObjectMapper JSON = new ObjectMapper();

    static EntryFamily family(Supplier<byte[]> json, Consumer<byte[]> adopt) {
        return EntryFamily.whole(TAG, () -> of(read(json.get())), changes -> {
            Map<String, JsonNode> all = new TreeMap<>(of(read(json.get())));
            changes.forEach((k, v) -> {
                if (v == null) all.remove(k);
                else all.put(k, v);
            });
            ObjectNode now = file(all);
            if (Stamps.same(now, read(json.get()))) return false;
            try {
                adopt.accept(JSON.writeValueAsBytes(now));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
            return true;
        });
    }

    static JsonNode read(byte[] json) {
        try {
            JsonNode n = json.length == 0 ? null : JSON.readTree(json);
            return n != null && n.isObject() ? n : JSON.createObjectNode();
        } catch (IOException e) {
            return JSON.createObjectNode();
        }
    }

    /** The pins as entries, under this family's own keys. */
    static Map<String, JsonNode> of(JsonNode root) {
        Map<String, JsonNode> out = new TreeMap<>();
        root.properties().forEach(c -> {
            for (JsonNode p : c.getValue()) if (p.path("id").isTextual()) out.put(Stamps.key(c.getKey(), identity(p)), p);
        });
        return out;
    }

    /** The merge's pins as a file of before holds them. */
    static Map<String, String> whole(Map<String, JsonNode> live) {
        return Map.of(VaultParts.PINNED, file(Stamps.own(live, TAG)).toString());
    }

    /** A file of before's pins, under their keys in the part. */
    static Map<String, JsonNode> tagged(Bundle old) {
        Map<String, JsonNode> out = new TreeMap<>();
        String json = old.settings().getOrDefault(VaultParts.PINNED, "");
        of(read(json.getBytes(java.nio.charset.StandardCharsets.UTF_8))).forEach((k, v) -> out.put(Stamps.key(TAG, k), v));
        return out;
    }

    private static String identity(JsonNode pin) {
        JsonNode sent = pin.get("sentAt");
        return sent != null && sent.isNumber() ? "sent:" + sent.asLong() + ":" + pin.path("preview").asText("") : "id:" + pin.path("id").asText();
    }

    /** The whole file: each chat's pins newest first (by when pinned), at most {@link #MAX_PER_CHAT}. */
    static ObjectNode file(Map<String, JsonNode> entries) {
        Map<String, List<JsonNode>> chats = new TreeMap<>();
        entries.forEach((k, v) -> {
            List<String> p = Stamps.parts(k);
            if (p.size() == 2 && v.isObject()) chats.computeIfAbsent(p.get(0), c -> new ArrayList<>()).add(v);
        });
        ObjectNode root = JSON.createObjectNode();
        chats.forEach((chat, pins) -> {
            pins.sort(Comparator.<JsonNode>comparingLong(n -> n.path("pinnedAt").asLong(0)).reversed().thenComparing(PinEntries::identity));
            ArrayNode a = root.putArray(chat);
            pins.stream().limit(MAX_PER_CHAT).forEach(a::add);
        });
        return root;
    }
}
