package app.unichat.cloud;

import app.unichat.settings.Settings;
import app.unichat.support.SafeFile;
import app.unichat.support.SharedSession;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The vault's {@code sessions} part: the login values of the cookie and token networks on each of the person's computers
 * ({@link SharedSession}), so another computer of theirs signs in by itself. Only ever sealed: it is one of
 * {@link VaultParts}' parts, synced only in an open round, and never plain ({@link Cloud.Part#plain}). Merged by key, the
 * later {@code at} winning; a removal is an entry of its own ({@code gone}), so a computer still signed in never brings
 * it back ({@link #BURIED}). What this computer holds of it is kept in {@code stored}, owner-only. Its values are live
 * secrets: none of them is ever logged, thrown or shown.
 */
final class SessionsPart {
    /** The keys this computer's bridges held at its last read (machine-only, a JSON list). */
    static final String HERE = "cloud.sessions.here";
    /** The keys a removal elsewhere buried here: skipped while still signed in here (machine-only, a JSON list). */
    static final String BURIED = "cloud.sessions.buried";
    /** What this computer and the vault last agreed on ({@link SyncedPart}'s base for this part). */
    static final String BASE = "cloud.base.sessions";
    /** Where this computer keeps what it holds of the part, in its data folder. */
    static final String FILE = "cloud-sessions.json";
    /** Google Messages pairs with one phone on one computer: never in the vault. */
    static final String GOOGLE_MESSAGES = "gmessages";
    private static final Pattern BRIDGE = Pattern.compile("[a-z][a-z0-9_-]{0,31}");
    private static final ObjectMapper JSON = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private final Path stored;
    private final Supplier<Map<String, List<SharedSession>>> read;
    private final Consumer<List<SharedSession>> arrived;
    private final SyncedPart part;
    /** The vault's live entries last handed to {@code arrived} in this session. */
    private List<SharedSession> told = List.of();

    /**
     * @param stored where this computer keeps what it holds of the part ({@code <data>/cloud-sessions.json})
     * @param read each bridge's logins here; a bridge missing from it couldn't be read, which is never a removal
     * @param arrived the vault's live entries, after each open round in which they changed
     */
    SessionsPart(Path stored, Supplier<Map<String, List<SharedSession>>> read, Consumer<List<SharedSession>> arrived) {
        this.stored = stored;
        this.read = read;
        this.arrived = arrived;
        this.part = SyncedPart.merged(Cloud.Part.SESSIONS.path(), "sessions", this::local, this::adopt);
    }

    SyncedPart part() { return part; }

    /** After an open round: the vault's live entries handed on when they changed since last told. */
    void roundDone() {
        List<SharedSession> live;
        synchronized (this) {
            live = load().entries().values().stream().filter(s -> !s.gone()).toList();
            if (live.equals(told)) return;
            told = live;
        }
        arrived.accept(live);
    }

    /** All of it forgotten here (the vault turned off, gone, or forgotten on this computer): the file and the keys. */
    synchronized void forget() {
        try {
            Files.deleteIfExists(stored);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Settings s = Settings.get();
        for (String k : new String[] {HERE, BURIED, BASE}) {
            if (s.getString(k) != null) s.set(k, null);
        }
        told = List.of();
        part.unseen();
    }

    /**
     * Per key, the later {@code at}; at the same time a removal, then the greater values' hash, so two computers always
     * agree. Keys only one side has are kept. Pure.
     */
    static Map<String, SharedSession> merge(Map<String, SharedSession> mine, Map<String, SharedSession> theirs) {
        Map<String, SharedSession> out = new TreeMap<>(mine);
        theirs.forEach((k, t) -> out.merge(k, t, SessionsPart::later));
        return out;
    }

    private static SharedSession later(SharedSession a, SharedSession b) {
        int at = a.at().compareTo(b.at());
        if (at != 0) return at > 0 ? a : b;
        if (a.gone() != b.gone()) return a.gone() ? a : b;
        return a.valuesHash().compareTo(b.valuesHash()) >= 0 ? a : b;
    }

    /**
     * This computer's version, from what its bridges hold now: a bridge that couldn't be read leaves its keys as they
     * were; a key buried here is skipped while signed in, and let go once signed out; values read anew (not as last
     * read here) are stored at {@code now}; a login without values keeps the last that worked; a key held at the last
     * read and gone now, its bridge read, is a removal.
     */
    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "this computer's own logins against what its bridge last gave, to tell whether they changed: nobody outside times it")
    private synchronized Bundle local(Instant now) {
        Map<String, List<SharedSession>> bridges = readHere();
        Kept kept = load();
        if (!kept.whole() && Settings.get().getString(BASE) != null) {
            // Lost here: never agreed on, or the vault's would be overwritten with less. Taken from the vault first.
            Settings.get().set(BASE, null);
            part.unseen();
        }
        Map<String, SharedSession> entries = new TreeMap<>(kept.entries());
        Map<String, String> lastRead = new TreeMap<>(kept.read());
        Set<String> buried = keys(BURIED);
        Set<String> present = new TreeSet<>();
        for (List<SharedSession> logins : bridges.values()) {
            for (SharedSession s : logins) {
                String k = s.key();
                present.add(k);
                if (buried.contains(k) || s.fields().isEmpty()) continue; // buried, or not working: as stored
                String hash = s.valuesHash();
                if (hash.equals(lastRead.get(k))) continue;
                lastRead.put(k, hash);
                entries.put(k, new SharedSession(s.bridge(), s.account(), now, false, s.fields()));
            }
        }
        for (String k : keys(HERE)) {
            if (!bridges.containsKey(bridgeOf(k))) {
                present.add(k); // not read: held as it was
            } else if (!present.contains(k)) {
                lastRead.remove(k);
                SharedSession was = entries.get(k);
                if (was == null || !was.gone()) entries.put(k, SharedSession.gone(bridgeOf(k), k.substring(k.indexOf('/') + 1), now));
            }
        }
        buried.removeIf(k -> bridges.containsKey(bridgeOf(k)) && !present.contains(k));
        save(new Kept(entries, lastRead, true), kept);
        setKeys(HERE, present);
        setKeys(BURIED, buried);
        return bundle(Cloud.machine(), now, entries.values());
    }

    /** The account's taken in, merged; whether this computer now holds anything the account lacks. */
    private synchronized boolean adopt(Bundle theirs) {
        Map<String, SharedSession> account = entries(theirs);
        Kept kept = load();
        Map<String, SharedSession> merged = merge(kept.entries(), account);
        Set<String> here = keys(HERE);
        Set<String> buried = keys(BURIED);
        merged.forEach((k, s) -> { if (s.gone() && here.contains(k)) buried.add(k); });
        save(new Kept(merged, kept.read(), true), kept);
        setKeys(BURIED, buried);
        return !merged.equals(account);
    }

    /** What the bridges hold, without Google Messages and anything that isn't a login of ours. */
    private Map<String, List<SharedSession>> readHere() {
        Map<String, List<SharedSession>> out = new TreeMap<>();
        read.get().forEach((bridge, logins) -> {
            if (valid(bridge)) out.put(bridge, logins.stream().filter(s -> s.bridge().equals(bridge) && !s.account().isEmpty()).toList());
        });
        return out;
    }

    private static boolean valid(String bridge) {
        return BRIDGE.matcher(bridge).matches() && !GOOGLE_MESSAGES.equals(bridge);
    }

    private static String bridgeOf(String key) {
        int slash = key.indexOf('/');
        return slash < 0 ? "" : key.substring(0, slash);
    }

    /** The part as it travels: key → the entry's JSON. */
    static Bundle bundle(String machine, Instant at, Collection<SharedSession> entries) {
        Map<String, String> out = new TreeMap<>();
        for (SharedSession s : entries) out.put(s.key(), entry(s).toString());
        return Bundle.of(machine, at, out, null);
    }

    /** The entries a bundle holds: only well-formed ones, under their own key, never Google Messages'. */
    static Map<String, SharedSession> entries(Bundle b) {
        Map<String, SharedSession> out = new TreeMap<>();
        b.settings().forEach((k, json) -> {
            SharedSession s = parse(json);
            if (s != null && s.key().equals(k)) out.put(k, s);
        });
        return out;
    }

    private static ObjectNode entry(SharedSession s) {
        ObjectNode n = JSON.createObjectNode().put("bridge", s.bridge()).put("account", s.account()).put("at", s.at().toString())
            .put("gone", s.gone());
        ObjectNode fields = n.putObject("fields");
        new TreeMap<>(s.fields()).forEach(fields::put);
        return n;
    }

    /** One entry from the account; null for what isn't one (nothing of it is ever told). */
    private static @Nullable SharedSession parse(String json) {
        try {
            return parse(JSON.readTree(json));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static @Nullable SharedSession parse(JsonNode n) {
        if (n == null || !n.path("bridge").isTextual() || !n.path("account").isTextual() || !n.path("at").isTextual()
            || !n.path("gone").isBoolean() || !n.path("fields").isObject()) return null;
        String bridge = n.get("bridge").asText();
        String account = n.get("account").asText();
        if (!valid(bridge) || account.isEmpty()) return null;
        Map<String, String> fields = new TreeMap<>();
        for (var f : n.get("fields").properties()) {
            if (!f.getValue().isTextual()) return null;
            fields.put(f.getKey(), f.getValue().asText());
        }
        boolean gone = n.get("gone").asBoolean();
        if (gone != fields.isEmpty()) return null; // a removal carries no values; a live entry carries some
        try {
            return new SharedSession(bridge, account, Instant.parse(n.get("at").asText()), gone, fields);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /**
     * What this computer holds: the part's entries as it last had them, and the values' hash of each login as its bridge
     * last gave it (so only a change here, never another computer's newer values, is stored anew); {@code whole} false
     * when the file was missing or didn't read.
     */
    private record Kept(Map<String, SharedSession> entries, Map<String, String> read, boolean whole) {}

    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "keys and hashes of this computer's own file, read back: nobody outside times it")
    private Kept load() {
        if (!Files.exists(stored)) return new Kept(Map.of(), Map.of(), false);
        try {
            JsonNode n = JSON.readTree(Files.readAllBytes(stored));
            Map<String, SharedSession> entries = new TreeMap<>();
            for (var e : n.path("entries").properties()) {
                SharedSession s = parse(e.getValue());
                if (s != null && s.key().equals(e.getKey())) entries.put(e.getKey(), s);
            }
            Map<String, String> hashes = new TreeMap<>();
            for (var e : n.path("read").properties()) if (e.getValue().isTextual()) hashes.put(e.getKey(), e.getValue().asText());
            return new Kept(entries, hashes, n.path("entries").isObject());
        } catch (IOException | RuntimeException e) {
            return new Kept(Map.of(), Map.of(), false);
        }
    }

    private void save(Kept now, Kept was) {
        if (now.equals(was)) return;
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        ObjectNode entries = n.putObject("entries");
        now.entries().forEach((k, s) -> entries.set(k, entry(s)));
        ObjectNode hashes = n.putObject("read");
        now.read().forEach(hashes::put);
        try {
            SafeFile.replace(stored, JSON.writeValueAsBytes(n), true);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Set<String> keys(String setting) {
        String json = Settings.get().getString(setting);
        Set<String> out = new TreeSet<>();
        if (json == null) return out;
        try {
            for (JsonNode k : JSON.readTree(json)) if (k.isTextual()) out.add(k.asText());
        } catch (IOException | RuntimeException e) {
            out.clear();
        }
        return out;
    }

    private static void setKeys(String setting, Set<String> keys) {
        try {
            String json = keys.isEmpty() ? null : JSON.writeValueAsString(new TreeSet<>(keys));
            if (!java.util.Objects.equals(json, Settings.get().getString(setting))) Settings.get().set(setting, json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
