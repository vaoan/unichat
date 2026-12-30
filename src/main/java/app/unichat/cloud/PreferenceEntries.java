package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.BooleanNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Each chat's choices and the folders ({@code preferences.json}) as entries of the settings part ({@link EntriesPart}):
 * one per chat and field ({@code chat}: the value, and whether it came from a server), one per folder (its name and the
 * rest but its chats) and one per chat in a folder ({@code in}), and the file's own other fields ({@code root}). Two
 * computers' choices for other chats, other flags or other folders never meet; a folder deleted, or a chat taken out of
 * one, is a removal. Taken back in as a whole file, its chats and folders kept in the order this computer has them, what's
 * new after it. Pure but for its two ends.
 */
final class PreferenceEntries {
    private PreferenceEntries() {}

    static final String TAG = "c";
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String CHAT = "chat";
    private static final String FOLDER = "folder";
    private static final String IN = "in";
    private static final String ROOT = "root";
    private static final String FROM_SERVER = "fromServer";

    /**
     * The family over the app's own file: {@code json} as it is now (null or nothing: none), {@code replace} takes a
     * whole file in its place.
     */
    static EntryFamily family(Supplier<byte[]> json, Predicate<byte[]> replace) {
        return EntryFamily.whole(TAG, () -> of(read(json.get())), changes -> {
            ObjectNode was = read(json.get());
            Map<String, @Nullable JsonNode> all = new TreeMap<>(of(was));
            all.putAll(changes);
            all.values().removeIf(java.util.Objects::isNull);
            ObjectNode now = file(was, nonNull(all));
            if (Stamps.same(was, now)) return false;
            try {
                return replace.test(JSON.writeValueAsBytes(now));
            } catch (IOException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** The merge's chats and folders as a whole file of before holds them. */
    static ObjectNode whole(Map<String, JsonNode> live) {
        return file(JSON.createObjectNode(), Stamps.own(live, TAG));
    }

    private static Map<String, JsonNode> nonNull(Map<String, @Nullable JsonNode> all) {
        Map<String, JsonNode> out = new TreeMap<>();
        all.forEach((k, v) -> { if (v != null) out.put(k, v); });
        return out;
    }

    private static ObjectNode read(byte @Nullable [] json) {
        try {
            JsonNode n = json == null || json.length == 0 ? null : JSON.readTree(json);
            return n instanceof ObjectNode o ? o : JSON.createObjectNode().put("version", 1);
        } catch (IOException e) {
            return JSON.createObjectNode().put("version", 1);
        }
    }

    /** A file of before's preferences as entries, under their keys in the part. */
    static Map<String, JsonNode> tagged(@Nullable JsonNode prefs) {
        Map<String, JsonNode> out = new TreeMap<>();
        if (prefs instanceof ObjectNode o) of(o).forEach((k, v) -> out.put(Stamps.key(TAG, k), v));
        return out;
    }

    /** The file's entries, under this family's own keys. */
    static Map<String, JsonNode> of(ObjectNode root) {
        Map<String, JsonNode> out = new TreeMap<>();
        root.properties().forEach(f -> {
            if (!Set.of("version", "chats", "folders").contains(f.getKey())) out.put(Stamps.key(ROOT, f.getKey()), f.getValue());
        });
        root.path("chats").properties().forEach(c -> {
            if (!(c.getValue() instanceof ObjectNode chat)) return;
            Set<String> fromServer = new LinkedHashSet<>();
            chat.path(FROM_SERVER).forEach(s -> fromServer.add(s.asText()));
            chat.properties().forEach(f -> {
                if (f.getKey().equals(FROM_SERVER)) return;
                ObjectNode v = JSON.createObjectNode();
                v.set("v", f.getValue());
                if (fromServer.contains(f.getKey())) v.put("s", true);
                out.put(Stamps.key(CHAT, c.getKey(), f.getKey()), v);
            });
        });
        for (JsonNode f : root.path("folders")) {
            if (!(f instanceof ObjectNode folder) || !folder.path("id").isTextual()) continue;
            String id = folder.path("id").asText();
            ObjectNode rest = folder.deepCopy();
            rest.remove(List.of("id", "chats"));
            out.put(Stamps.key(FOLDER, id), rest);
            for (JsonNode k : folder.path("chats")) out.put(Stamps.key(IN, id, k.asText()), BooleanNode.TRUE);
        }
        return out;
    }

    /** The whole file {@code entries} make, in {@code was}'s order where it has them (the chats, the folders, their chats). */
    static ObjectNode file(ObjectNode was, Map<String, JsonNode> entries) {
        ObjectNode root = JSON.createObjectNode().put("version", was.path("version").asInt(1));
        Map<String, @Nullable ObjectNode> chats = new LinkedHashMap<>();
        was.path("chats").properties().forEach(c -> chats.put(c.getKey(), null));
        Map<String, @Nullable ObjectNode> folders = new LinkedHashMap<>();
        Map<String, Set<String>> members = new LinkedHashMap<>();
        for (JsonNode f : was.path("folders")) {
            String id = f.path("id").asText();
            folders.put(id, null);
            Set<String> in = members.computeIfAbsent(id, k -> new LinkedHashSet<>());
            f.path("chats").forEach(k -> in.add(k.asText()));
        }
        Map<String, Set<String>> nowIn = new LinkedHashMap<>();
        entries.forEach((key, v) -> {
            List<String> p = Stamps.parts(key);
            if (p.size() == 2 && p.get(0).equals(ROOT)) root.set(p.get(1), v);
            else if (p.size() == 3 && p.get(0).equals(CHAT)) chat(chats, p.get(1), p.get(2), v);
            else if (p.size() == 2 && p.get(0).equals(FOLDER) && v.isObject()) folders.put(p.get(1), (ObjectNode) v);
            else if (p.size() == 3 && p.get(0).equals(IN)) nowIn.computeIfAbsent(p.get(1), k -> new LinkedHashSet<>()).add(p.get(2));
        });
        ObjectNode cs = root.putObject("chats");
        chats.forEach((k, c) -> { if (c != null) cs.set(k, c); });
        ArrayNode fs = root.putArray("folders");
        folders.forEach((id, rest) -> {
            if (rest == null) return;
            ObjectNode f = fs.addObject().put("id", id);
            f.setAll(rest);
            ArrayNode keys = f.putArray("chats");
            Set<String> in = nowIn.getOrDefault(id, Set.of());
            List<String> ordered = new ArrayList<>(members.getOrDefault(id, Set.of()));
            ordered.retainAll(in);
            in.stream().filter(k -> !ordered.contains(k)).forEach(ordered::add);
            ordered.forEach(keys::add);
        });
        return root;
    }

    /** One chat's field from its entry: the value, and among those that came from a server when it did. */
    private static void chat(Map<String, @Nullable ObjectNode> chats, String key, String field, JsonNode entry) {
        if (!entry.has("v")) return;
        ObjectNode c = chats.get(key);
        if (c == null) {
            c = JSON.createObjectNode();
            chats.put(key, c);
        }
        c.set(field, entry.get("v"));
        if (entry.path("s").asBoolean(false)) {
            ArrayNode from = c.get(FROM_SERVER) instanceof ArrayNode a ? a : c.putArray(FROM_SERVER);
            from.add(field);
        }
    }
}
