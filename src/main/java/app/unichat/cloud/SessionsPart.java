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
import java.util.Comparator;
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
 * {@link VaultParts}' parts, synced only in an open round, and never plain ({@link Cloud.Part#plain}). Merged by key in
 * one total order ({@link #merge}); a removal is an entry of its own ({@code gone}), so a computer still signed in never brings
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
    /** The vault's live entries last handed to {@code arrived} in this session: none is said once, when they go. */
    private List<SharedSession> told = List.of();

    /**
     * @param stored where this computer keeps what it holds of the part ({@code <data>/cloud-sessions.json})
     * @param read each bridge's logins here; a bridge missing from it couldn't be read, which is never a removal
     * @param arrived the vault's live entries, after each open round (none only once, when the last went)
     */
    SessionsPart(Path stored, Supplier<Map<String, List<SharedSession>>> read, Consumer<List<SharedSession>> arrived) {
        this.stored = stored;
        this.read = read;
        this.arrived = arrived;
        this.part = SyncedPart.merged(Cloud.Part.SESSIONS.path(), "sessions", this::local, this::adopt);
    }

    SyncedPart part() { return part; }

    /**
     * After an open round: the vault's live entries handed on, each round, so a sign-in that failed for a reason not its
     * values' (the bridge didn't start, the network) is tried again; the sign-in skips what's here or was refused.
     */
    void roundDone() {
        List<SharedSession> live;
        synchronized (this) {
            live = load().entries().values().stream().map(Entry::session).filter(s -> !s.gone()).toList();
            if (live.isEmpty() && told.isEmpty()) return; // none, and none told: nothing to say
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
        for (String k : new String[] {HERE, BURIED, BASE, SharedSession.REFUSED}) {
            if (s.getString(k) != null) s.set(k, null);
        }
        told = List.of();
        part.unseen();
    }

    /**
     * One entry of the part, and since when its login was signed in on the computer that sent it ({@code since}): kept
     * through renewals of its values, so a removal is never undone by values renewed on a computer that had signed in
     * before it. A removal's {@code since} is its {@code at}.
     */
    record Entry(SharedSession session, Instant since) {
        static Entry gone(String key, Instant at) {
            return new Entry(SharedSession.gone(bridgeOf(key), accountOf(key), at), at);
        }
    }

    /**
     * Per key, the later of the two by one total order, so the result never depends on the order entries arrive in, on
     * any computer: each entry stands at the time it began (a removal at its {@code at}, a live entry at its
     * {@code since}), a removal winning a tie (it beats an entry signed in before or with it, and loses only to one
     * signed in after it); then the later {@code at} (renewed values), then the greater values' hash, so two computers
     * always agree. Keys only one side has are kept. Pure.
     */
    static Map<String, Entry> merge(Map<String, Entry> mine, Map<String, Entry> theirs) {
        Map<String, Entry> out = new TreeMap<>(mine);
        theirs.forEach((k, t) -> out.merge(k, t, SessionsPart::later));
        return out;
    }

    private static final Comparator<Entry> ORDER = Comparator.comparing(SessionsPart::began)
        .thenComparing(e -> e.session().gone())
        .thenComparing(e -> e.session().at())
        .thenComparing(e -> e.session().valuesHash());

    private static Instant began(Entry e) {
        return e.session().gone() ? e.session().at() : e.since();
    }

    private static Entry later(Entry a, Entry b) {
        return ORDER.compare(a, b) >= 0 ? a : b;
    }

    /**
     * This computer's version, from what its bridges hold now: a bridge that couldn't be read leaves its keys as they
     * were; a key buried here is skipped while signed in, and let go once signed out; values read anew (not as last
     * read here) are stored at {@code now}, signed in since this computer first read the login (or since the vault's
     * entry it was signed in with); a login without values keeps the last that worked; a key held at the last read and
     * gone now, its bridge read, is a removal.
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
        Map<String, Entry> entries = new TreeMap<>(kept.entries());
        Map<String, String> lastRead = new TreeMap<>(kept.read());
        Map<String, Instant> since = new TreeMap<>(kept.since());
        Set<String> buried = keys(BURIED);
        Set<String> present = new TreeSet<>();
        for (List<SharedSession> logins : bridges.values()) {
            for (SharedSession s : logins) {
                String k = s.key();
                present.add(k);
                if (buried.contains(k) || s.fields().isEmpty()) continue; // buried, or not working: as stored
                String hash = s.valuesHash();
                if (hash.equals(lastRead.get(k))) continue;
                Instant signedIn = since.get(k);
                if (signedIn == null || !lastRead.containsKey(k)) signedIn = firstRead(entries.get(k), hash, now);
                lastRead.put(k, hash);
                since.put(k, signedIn);
                entries.put(k, new Entry(new SharedSession(s.bridge(), s.account(), now, false, s.fields()), signedIn));
            }
        }
        for (String k : keys(HERE)) {
            if (!bridges.containsKey(bridgeOf(k))) {
                present.add(k); // not read: held as it was
            } else if (!present.contains(k)) {
                lastRead.remove(k);
                since.remove(k);
                Entry was = entries.get(k);
                if (was == null || !was.session().gone()) entries.put(k, Entry.gone(k, now));
            }
        }
        buried.removeIf(k -> bridges.containsKey(bridgeOf(k)) && !present.contains(k));
        save(new Kept(entries, lastRead, since, true), kept);
        setKeys(HERE, present);
        setKeys(BURIED, buried);
        return bundleOf(Cloud.machine(), now, entries);
    }

    /**
     * Since when a login read here for the first time was signed in: as old as the vault's live entry when it holds
     * the same values (this computer was signed in with them), else {@code now}.
     */
    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "the vault's values against this computer's own, to tell whether it was signed in with them: nobody outside times it")
    private static Instant firstRead(@Nullable Entry vault, String hash, Instant now) {
        return vault != null && !vault.session().gone() && vault.session().valuesHash().equals(hash) ? vault.since() : now;
    }

    /** The account's taken in, merged; whether this computer now holds anything the account lacks. */
    private synchronized boolean adopt(Bundle theirs) {
        Map<String, Entry> account = parsed(theirs);
        Kept kept = load();
        Map<String, Entry> merged = merge(kept.entries(), account);
        Set<String> here = keys(HERE);
        Set<String> buried = keys(BURIED);
        Map<String, Instant> since = new TreeMap<>(kept.since());
        for (Map.Entry<String, Entry> m : Map.copyOf(merged).entrySet()) {
            String k = m.getKey();
            Entry e = m.getValue();
            if (e.session().gone() && here.contains(k)) buried.add(k);
            Entry vault = account.get(k);
            if (e.session().gone() || vault == null || vault.session().gone() || !vault.since().isBefore(e.since())) continue;
            // The same values are the same sign-in, wherever it was read: as old as the vault's. Done here, after the
            // merge, so the merge itself stays one order whatever order entries arrive in.
            if (vault.session().valuesHash().equals(e.session().valuesHash())) merged.put(k, new Entry(e.session(), vault.since()));
            Instant mine = since.get(k);
            // Signed in here with values the vault had earlier: as old as them, through every renewal after.
            if (mine != null && vault.since().isBefore(mine) && vault.session().valuesHash().equals(kept.read().get(k))) {
                since.put(k, vault.since());
            }
        }
        save(new Kept(merged, kept.read(), since, true), kept);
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

    /** A key's bridge ({@link SharedSession#key}: {@code bridge/account}); "" for none. */
    private static String bridgeOf(String key) {
        int slash = key.indexOf('/');
        return slash < 0 ? "" : key.substring(0, slash);
    }

    /** A key's account, all after its bridge. */
    private static String accountOf(String key) {
        return key.substring(key.indexOf('/') + 1);
    }

    /** The part as it travels, each entry signed in since its {@code at} (tests: another computer's part). */
    static Bundle bundle(String machine, Instant at, Collection<SharedSession> entries) {
        Map<String, Entry> out = new TreeMap<>();
        for (SharedSession s : entries) out.put(s.key(), new Entry(s, s.at()));
        return bundleOf(machine, at, out);
    }

    /** The part as it travels: key → the entry's JSON. */
    private static Bundle bundleOf(String machine, Instant at, Map<String, Entry> entries) {
        Map<String, String> out = new TreeMap<>();
        entries.forEach((k, e) -> out.put(k, entry(e).toString()));
        return Bundle.of(machine, at, out, null);
    }

    /** The sessions a bundle holds: only well-formed ones, under their own key, never Google Messages'. */
    static Map<String, SharedSession> entries(Bundle b) {
        Map<String, SharedSession> out = new TreeMap<>();
        parsed(b).forEach((k, e) -> out.put(k, e.session()));
        return out;
    }

    private static Map<String, Entry> parsed(Bundle b) {
        Map<String, Entry> out = new TreeMap<>();
        b.settings().forEach((k, json) -> {
            Entry e = parse(json);
            if (e != null && e.session().key().equals(k)) out.put(k, e);
        });
        return out;
    }

    private static ObjectNode entry(Entry e) {
        SharedSession s = e.session();
        ObjectNode n = JSON.createObjectNode().put("bridge", s.bridge()).put("account", s.account()).put("at", s.at().toString())
            .put("gone", s.gone());
        if (!s.gone()) n.put("since", e.since().toString());
        ObjectNode fields = n.putObject("fields");
        new TreeMap<>(s.fields()).forEach(fields::put);
        return n;
    }

    /** One entry from the account; null for what isn't one (nothing of it is ever told). */
    private static @Nullable Entry parse(String json) {
        try {
            return parse(JSON.readTree(json));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static @Nullable Entry parse(JsonNode n) {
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
            Instant at = Instant.parse(n.get("at").asText());
            // A live entry without a sign-in time is as old as it can be: it never outlives a removal.
            Instant since = gone ? at : n.path("since").isTextual() ? Instant.parse(n.get("since").asText()) : Instant.EPOCH;
            return new Entry(new SharedSession(bridge, account, at, gone, fields), since);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }

    /**
     * What this computer holds: the part's entries as it last had them, and per login the values' hash as its bridge
     * last gave it (so only a change here, never another computer's newer values, is stored anew) and since when it was
     * signed in here; {@code whole} false when the file was missing or didn't read.
     */
    private record Kept(Map<String, Entry> entries, Map<String, String> read, Map<String, Instant> since, boolean whole) {}

    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "keys and hashes of this computer's own file, read back: nobody outside times it")
    private Kept load() {
        if (!Files.exists(stored)) return new Kept(Map.of(), Map.of(), Map.of(), false);
        try {
            JsonNode n = JSON.readTree(Files.readAllBytes(stored));
            Map<String, Entry> entries = new TreeMap<>();
            for (var e : n.path("entries").properties()) {
                Entry entry = parse(e.getValue());
                if (entry != null && entry.session().key().equals(e.getKey())) entries.put(e.getKey(), entry);
            }
            Map<String, String> hashes = new TreeMap<>();
            for (var e : n.path("read").properties()) if (e.getValue().isTextual()) hashes.put(e.getKey(), e.getValue().asText());
            Map<String, Instant> signedIn = new TreeMap<>();
            for (var e : n.path("since").properties()) if (e.getValue().isTextual()) signedIn.put(e.getKey(), Instant.parse(e.getValue().asText()));
            return new Kept(entries, hashes, signedIn, n.path("entries").isObject());
        } catch (IOException | RuntimeException e) {
            return new Kept(Map.of(), Map.of(), Map.of(), false);
        }
    }

    private void save(Kept now, Kept was) {
        if (now.equals(was)) return;
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        ObjectNode entries = n.putObject("entries");
        now.entries().forEach((k, e) -> entries.set(k, entry(e)));
        ObjectNode hashes = n.putObject("read");
        now.read().forEach(hashes::put);
        ObjectNode signedIn = n.putObject("since");
        now.since().forEach((k, at) -> signedIn.put(k, at.toString()));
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
