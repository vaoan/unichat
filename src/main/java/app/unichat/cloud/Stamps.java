package app.unichat.cloud;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * What every part merged per entry shares ({@link EntriesPart}): an entry's key (a JSON array of its parts, so any text
 * fits in each), its value as one canonical text, the merge of two computers' entries, what changed here since last seen,
 * and the entries as the account's file writes them. Pure.
 */
final class Stamps {
    private Stamps() {}

    private static final ObjectMapper JSON = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);
    /**
     * The most entries a file of the account may hold: more is refused whole, the same on every computer (the account
     * is anyone's who gets into it, and every entry is looked at each round).
     */
    static final int MAX = 200_000;
    /**
     * How far ahead of this computer's clock an entry may be stamped: another computer's clock a little ahead. Further is
     * a time no clock gives (planted, or a clock gone wrong), left out: it would win over every change for good.
     */
    static final java.time.Duration AHEAD = java.time.Duration.ofDays(1);

    /** An entry's key made of these parts, in order. */
    static String key(String... parts) {
        try {
            return JSON.writeValueAsString(List.of(parts));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The parts of {@code key}; empty for a key that isn't one of {@link #key}'s. */
    static List<String> parts(String key) {
        try {
            JsonNode n = JSON.readTree(key);
            if (n == null || !n.isArray()) return List.of();
            List<String> out = new ArrayList<>();
            for (JsonNode p : n) {
                if (!p.isTextual()) return List.of();
                out.add(p.asText());
            }
            return out;
        } catch (IOException e) {
            return List.of();
        }
    }

    /** {@code value} as one text, the same however its fields were ordered or its numbers read; "" for none. */
    static String text(@Nullable JsonNode value) {
        if (value == null) return "";
        try {
            return JSON.writeValueAsString(JSON.treeToValue(value, Object.class));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    static boolean same(@Nullable JsonNode a, @Nullable JsonNode b) {
        if (a == null || b == null) return a == b;
        return text(a).equals(text(b));
    }

    /** Both sides' entries met per key ({@link Stamp#later}); keys only one has are kept. */
    static Map<String, Stamp> merge(Map<String, Stamp> a, Map<String, Stamp> b) {
        Map<String, Stamp> out = new TreeMap<>(a);
        b.forEach((k, s) -> out.put(k, Stamp.later(out.get(k), s)));
        return out;
    }

    /**
     * {@code entries} with what changed here since {@code seen} stamped {@code now}: a value that's another, a key new
     * here, or one gone that this computer {@code knows} about (one it can't tell of, a chat not on it, is never a removal).
     */
    static Map<String, Stamp> noted(Map<String, Stamp> entries, Map<String, JsonNode> seen, Map<String, JsonNode> here,
                                    Predicate<String> knows, Instant now) {
        Map<String, Stamp> out = new TreeMap<>(entries);
        java.util.SortedSet<String> keys = new TreeSet<>(seen.keySet());
        keys.addAll(here.keySet());
        for (String k : keys) {
            JsonNode was = seen.get(k);
            JsonNode is = here.get(k);
            if (is == null && !knows.test(k)) continue;
            if (same(was, is)) continue;
            Stamp held = out.get(k);
            if (held != null && same(held.value(), is)) continue; // as the entries have it already (taken in here)
            Instant at = held != null && !held.at().isBefore(now) ? held.at().plusMillis(1) : now; // after what it changes
            out.put(k, is == null ? Stamp.removed(at) : new Stamp(is, at));
        }
        return out;
    }

    /** The values that stand, without the removals. */
    static Map<String, JsonNode> live(Map<String, Stamp> entries) {
        Map<String, JsonNode> out = new TreeMap<>();
        entries.forEach((k, s) -> {
            JsonNode v = s.value();
            if (v != null) out.put(k, v);
        });
        return out;
    }

    /** The entries as a file writes them: each key with {@code at} and its value {@code v}, or {@code gone}. */
    static ObjectNode json(Map<String, Stamp> entries) {
        ObjectNode n = JSON.createObjectNode();
        entries.forEach((k, s) -> {
            ObjectNode e = n.putObject(k).put("at", s.at().toString());
            JsonNode v = s.value();
            if (v == null) e.put("gone", true);
            else e.set("v", v);
        });
        return n;
    }

    /**
     * The entries {@code n} holds; one that isn't one (no time, neither a value nor a removal) or stamped after
     * {@code latest} (null: any time, this computer's own file) is left out, and more than {@link #MAX} is refused whole.
     */
    static Map<String, Stamp> read(JsonNode n, @Nullable Instant latest) throws IOException {
        Map<String, Stamp> out = new TreeMap<>();
        if (!n.isObject()) return out;
        if (n.size() > MAX) throw new TooMany();
        for (var e : n.properties()) {
            Stamp s = stamp(e.getValue());
            if (s != null && (latest == null || !s.at().isAfter(latest))) out.put(e.getKey(), s);
        }
        return out;
    }

    private static @Nullable Stamp stamp(JsonNode e) {
        if (!e.isObject() || !e.path("at").isTextual()) return null;
        Instant at;
        try {
            at = Instant.parse(e.path("at").asText());
        } catch (RuntimeException bad) {
            return null;
        }
        if (e.path("gone").asBoolean(false)) return Stamp.removed(at);
        JsonNode v = e.get("v");
        return v == null || v.isMissingNode() ? null : new Stamp(v, at);
    }

    /** A file of more than {@link #MAX} entries: not one of ours. */
    static final class TooMany extends IOException {
        private static final long serialVersionUID = 1L;

        TooMany() {
            super("A merged part holding more than " + MAX + " entries");
        }
    }

    /** The values of {@code tag}'s family, under its own keys. */
    static Map<String, JsonNode> own(Map<String, JsonNode> tagged, String tag) {
        Map<String, JsonNode> out = new TreeMap<>();
        tagged.forEach((k, v) -> {
            List<String> p = parts(k);
            if (p.size() == 2 && p.get(0).equals(tag)) out.put(p.get(1), v);
        });
        return out;
    }

    /** What {@link #json} writes, as one text to hash: the same entries, the same text. */
    static String hash(Map<String, Stamp> entries) {
        return app.unichat.support.Hashes.sha256(text(json(entries)));
    }
}
