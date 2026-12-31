package app.unichat.assist;

import app.unichat.api.StyleCorrection;
import app.unichat.support.Hashes;
import app.unichat.support.OtherClocks;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;

/**
 * Corrections to drafts kept in a file, each with when it was made, shared by the person's computers: the newest
 * {@code max} by when they were made, wherever, so every computer keeps the same ones (those not learned from yet, and
 * those learned from, {@link WritingStyle}). Each is known by what was drafted and what was sent ({@link #key}); of two
 * with one key, every computer keeps the same ({@link #later}). Not thread-safe: its owner's lock.
 */
final class Corrections {
    /** The longest draft, sent text or context taken from the account: far more than a message the AI drafts. */
    static final int MAX_TEXT = 8_000;
    /** The longest chat id taken from the account (it's only ever compared). */
    static final int MAX_CHAT_ID = 255;
    /** The longest one taken as it travels (its JSON's text): its fields at their longest, and room for a later version's. */
    static final int MAX_JSON = 64_000;
    /** A field a later Unichat adds is kept as it came, never a reason to drop the whole correction. */
    private static final ObjectMapper JSON = new ObjectMapper()
        .configure(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /**
     * {@code at}: when it was made, in milliseconds (one of before: its place in the file); {@code key}: its {@link #key};
     * {@code json}: as it travels, with {@code at}, kept as it came (with what a later version adds).
     */
    private record Made(StyleCorrection c, long at, String key, ObjectNode json) {
        Made(StyleCorrection c, long at) {
            this(c, at, Corrections.key(c), JSON.<ObjectNode>valueToTree(c).put("at", at));
        }
    }

    private final Path file;
    private final int max;
    private final Clock clock;
    /** Oldest first. */
    private final List<Made> list = new ArrayList<>();
    /** Its file was damaged (set aside): what's missing here says nothing of the account's until the account's come. */
    private boolean damaged;
    /** Those taken away here since (while damaged, the removals that are known). */
    private final java.util.Set<String> goneHere = new java.util.HashSet<>();

    Corrections(Path file, int max, Clock clock) {
        this.file = file;
        this.max = max;
        this.clock = clock;
        List<Made> read = load(file);
        if (read != null) list.addAll(read);
        else {
            damaged = true;
            setAside(file);
        }
    }

    /** Whether one missing here was taken away here (else it's only not known: its file was damaged). */
    boolean knows(String key) {
        return !damaged || goneHere.contains(key) || list.stream().anyMatch(m -> m.key().equals(key));
    }

    /** Oldest first. A copy. */
    List<StyleCorrection> all() {
        return list.stream().map(Made::c).toList();
    }

    /** Whether one is known by {@code key}. */
    boolean has(String key) {
        return list.stream().anyMatch(m -> m.key().equals(key));
    }

    /** Made now (the same again: made now, once). */
    void add(StyleCorrection c) {
        String k = key(c);
        list.removeIf(m -> m.key().equals(k)); // the same again: once, made now
        long last = list.isEmpty() ? 0 : list.getLast().at();
        list.add(new Made(c, Math.max(clock.millis(), last + 1)));
        trim();
        save();
    }

    /** Whether the one known by {@code key} went. */
    boolean remove(String key) {
        if (!list.removeIf(m -> m.key().equals(key))) return false;
        if (damaged) goneHere.add(key);
        save();
        return true;
    }

    /** Every one goes, everywhere: those this computer lost with its file too (none missing here is only not known). */
    void clear() {
        list.clear();
        damaged = false;
        goneHere.clear();
        save();
    }

    /** As the cloud carries them: each by its key, with when it was made. */
    Map<String, JsonNode> entries() {
        Map<String, JsonNode> out = new TreeMap<>();
        for (Made m : list) out.put(m.key(), m.json().deepCopy());
        return out;
    }

    /**
     * Another computer's taken in as they came (a null value: learned or forgotten there, so it goes here too), never
     * one {@code refused} here; of one held here too, the {@link #later}; the newest {@code max} kept. Whether any changed.
     */
    boolean adopt(Map<String, @Nullable JsonNode> changes, Predicate<String> refused) {
        boolean any = false;
        Map<String, Made> held = new HashMap<>();
        list.forEach(m -> held.put(m.key(), m));
        long latest = latest();
        for (var e : changes.entrySet()) {
            String k = e.getKey();
            JsonNode v = e.getValue();
            if (v == null) {
                if (held.remove(k) != null) any |= list.removeIf(m -> m.key().equals(k));
                continue;
            }
            Made came = refused.test(k) ? null : made(v, k, latest);
            Made mine = held.get(k);
            if (came == null || (mine != null && later(mine, came) == mine)) continue; // mine goes up, the other takes it
            if (mine != null) list.remove(mine);
            list.add(came);
            held.put(k, came);
            any = true;
            if (list.size() > 2 * max) trim(); // many from the account: never more than a few held at once
        }
        trim();
        damaged = false; // the account's are in: from now on what goes here goes everywhere
        goneHere.clear();
        if (any) save();
        return any;
    }

    /** Whether the account's {@code v} is one, known by {@code key}, that {@link #adopt} would take as it came. */
    boolean isOne(JsonNode v, String key) {
        return made(v, key, latest()) != null;
    }

    /** The latest a correction can say it was made: another computer's clock may be ahead. */
    private long latest() {
        return clock.instant().plus(OtherClocks.AHEAD).toEpochMilli();
    }

    /** What every computer knows a correction by: what was drafted and what was sent. */
    static String key(StyleCorrection c) {
        return Hashes.sha256(c.draft() + '\0' + c.sent());
    }

    /**
     * The correction the account's {@code v} holds, if it is one, no larger than one is, and {@code key} is its own;
     * null otherwise (anyone may write the account).
     */
    static @Nullable StyleCorrection parse(JsonNode v, String key) {
        if (!v.isObject() || v.toString().length() > MAX_JSON) return null;
        ObjectNode fields = ((ObjectNode) v).deepCopy();
        fields.remove("at");
        try {
            StyleCorrection c = JSON.treeToValue(fields, StyleCorrection.class);
            return c != null && fits(c) && key(c).equals(key) ? c : null;
        } catch (IOException | IllegalArgumentException bad) {
            return null; // not a correction: left out
        }
    }

    /** As {@link #parse}, with when it was made: none, before any, or later than a clock gives, it's none (as it came, or not at all). */
    private static @Nullable Made made(JsonNode v, String key, long latest) {
        StyleCorrection c = parse(v, key);
        long at = v.path("at").canConvertToExactIntegral() ? v.path("at").asLong() : -1;
        return c == null || at < 0 || at > latest ? null : new Made(c, at, key, ((ObjectNode) v).deepCopy());
    }

    /** Of two with one key, the one every computer keeps: the later made, then the greater as it travels. */
    private static Made later(Made a, Made b) {
        if (a.at() != b.at()) return a.at() > b.at() ? a : b;
        return a.json().toString().compareTo(b.json().toString()) >= 0 ? a : b;
    }

    private static boolean fits(StyleCorrection c) {
        String draft = c.draft();
        String sent = c.sent();
        String context = c.context();
        String chatId = c.chatId();
        return draft != null && sent != null && draft.length() <= MAX_TEXT && sent.length() <= MAX_TEXT
            && (context == null || context.length() <= MAX_TEXT) && (chatId == null || chatId.length() <= MAX_CHAT_ID);
    }

    /** By when they were made, the oldest going past {@code max}: every computer drops the same ones. */
    private void trim() {
        list.sort(Comparator.comparingLong(Made::at).thenComparing(Made::key));
        while (list.size() > max) list.removeFirst();
    }

    private void save() {
        ArrayNode a = JSON.createArrayNode();
        list.forEach(m -> a.add(m.json()));
        try {
            SafeFile.at(file, ".part").write(JSON.writeValueAsBytes(a));
        } catch (IOException e) {
            System.err.println("Could not save " + file.getFileName() + ": " + e.getClass().getSimpleName());
        }
    }

    /** Its file's, oldest first (one of before, with no time: in its order); null when damaged. */
    private static @Nullable List<Made> load(Path f) {
        List<Made> out = new ArrayList<>();
        try {
            if (!Files.exists(f)) return out;
            JsonNode a = JSON.readTree(Files.readString(f, StandardCharsets.UTF_8));
            for (JsonNode v : a) {
                if (!v.isObject()) continue;
                ObjectNode kept = ((ObjectNode) v).deepCopy();
                long at = kept.path("at").asLong(out.size());
                ObjectNode fields = kept.deepCopy();
                fields.remove("at");
                StyleCorrection c = JSON.treeToValue(fields, StyleCorrection.class);
                if (c != null && c.draft() != null && c.sent() != null) out.add(new Made(c, at, key(c), kept.put("at", at)));
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        return out;
    }

    /** A damaged file kept beside it ({@code .damaged}), never read again. */
    private static void setAside(Path f) {
        try {
            Files.move(f, f.resolveSibling(f.getFileName() + ".damaged"), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            System.err.println("Could not set the damaged " + f.getFileName() + " aside: " + e.getClass().getSimpleName());
        }
    }
}
