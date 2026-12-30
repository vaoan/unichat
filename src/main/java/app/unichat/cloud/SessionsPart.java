package app.unichat.cloud;

import app.unichat.api.CloudSync;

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
import java.time.format.DateTimeParseException;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * The vault's {@code sessions} part: the login values of the cookie and token networks on each of the person's computers
 * ({@link SharedSession}), so another computer of theirs signs in by itself. Only ever sealed: it is one of
 * {@link VaultParts}' parts, synced only in an open round, and never plain ({@link CloudSync.Part#plain}). Merged by key in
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
    /**
     * The most other sign-ins a key may hold as read ({@link #parse(JsonNode)}): one per computer signed in to that
     * account, never near it; each one read is met with all the others, so thousands took minutes every round.
     */
    static final int MAX_OTHERS = 32;
    private static final Pattern BRIDGE = Pattern.compile("[a-z][a-z0-9_-]{0,31}");
    private static final ObjectMapper JSON = new ObjectMapper().configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true);

    private final Path stored;
    private final Supplier<Map<String, List<SharedSession>>> read;
    private final java.util.function.BiConsumer<List<SharedSession>, List<SharedSession>> arrived;
    private final SyncedPart part;
    /** The vault's live entries last handed to {@code arrived} in this session: none is said once, when they go. */
    private List<SharedSession> told = List.of();
    /** This computer's working sessions as {@link #local} last read them (none before its first read): handed with the vault's. */
    private List<SharedSession> lastReadHere = List.of();

    /**
     * @param stored where this computer keeps what it holds of the part ({@code <data>/cloud-sessions.json})
     * @param read each bridge's logins here; a bridge missing from it couldn't be read, which is never a removal
     * @param arrived the vault's live entries after each open round (none only once, when the last went), with this
     *                computer's own working sessions as the round last read them
     */
    SessionsPart(Path stored, Supplier<Map<String, List<SharedSession>>> read, java.util.function.BiConsumer<List<SharedSession>, List<SharedSession>> arrived) {
        this.stored = stored;
        this.read = read;
        this.arrived = arrived;
        this.part = SyncedPart.merged(CloudSync.Part.SESSIONS.path(), "sessions", this::local, this::adopt);
    }

    SyncedPart part() { return part; }

    /**
     * After an open round: the vault's live entries handed on, each round, so a sign-in that failed for a reason not its
     * values' (the bridge didn't start, the network) is tried again; the sign-in skips what's here or was refused.
     */
    void roundDone() {
        List<SharedSession> live;
        List<SharedSession> own;
        synchronized (this) {
            live = load().entries().values().stream().map(Entry::session).filter(s -> !s.gone()).toList();
            own = lastReadHere;
            if (live.isEmpty() && told.isEmpty()) return; // none, and none told: nothing to say
            told = live;
        }
        arrived.accept(live, own);
    }

    /** All of it forgotten here (the vault turned off, gone, or forgotten on this computer): the file and the keys. */
    synchronized void forget() {
        try {
            Files.deleteIfExists(stored);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Settings s = Settings.get();
        for (String k : new String[] {HERE, BURIED, BASE, SharedSession.REFUSED}) s.clear(k);
        told = List.of();
        part.unseen();
    }

    /**
     * One key of the part as it stands ({@link SessionsMerge}): the entry shown, since when its login was signed in on the
     * computer that sent it ({@code since}: kept through renewals of its values, so a removal is never undone by values
     * renewed on a computer that had signed in before it), the latest removal seen ({@code removed}; a removal's own
     * {@code at}, and its {@code since}), and the other live entries signed in after that removal that the one shown
     * doesn't beat both ways ({@code others}, each alone).
     */
    record Entry(SharedSession session, Instant since, @Nullable Instant removed, List<Entry> others) {
        Entry {
            others = List.copyOf(others);
        }

        /** An entry alone: a live one with no removal seen, or a removal. */
        Entry(SharedSession session, Instant since) {
            this(session, since, session.gone() ? session.at() : null, List.of());
        }

        static Entry gone(String key, Instant at) {
            return new Entry(SharedSession.gone(bridgeOf(key), accountOf(key), at), at);
        }
    }

    /** Per key, all both sides hold, met as {@link SessionsMerge} says: the same whatever order they arrive in. Pure. */
    static Map<String, Entry> merge(Map<String, Entry> mine, Map<String, Entry> theirs) {
        return SessionsMerge.merge(mine, theirs);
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
        lastReadHere = bridges.values().stream().flatMap(List::stream).filter(s -> !s.fields().isEmpty()).toList();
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
                Entry fresh = new Entry(new SharedSession(s.bridge(), s.account(), now, false, s.fields()), signedIn);
                Entry was = entries.get(k);
                entries.put(k, was == null ? fresh : SessionsMerge.meet(was, fresh)); // the removal seen and others' sign-ins kept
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
            if (e.session().gone()) continue;
            // The same values are the same sign-in, wherever it was read: as old as the earliest of them, here or in the
            // vault. Done here, after the merge, so the merge itself stays the same whatever order entries arrive in.
            Instant first = earliestWithSameValues(e, kept.entries().get(k), vault);
            if (first.isBefore(e.since())) merged.put(k, SessionsMerge.since(e, first));
            if (vault == null || vault.session().gone() || !vault.since().isBefore(e.since())) continue;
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

    /** The earliest {@code since} of a live entry with {@code shown}'s values, in it or in {@code more}. */
    @SuppressFBWarnings(value = "UNSAFE_HASH_EQUALS", justification = "the values' hashes of this computer's and the vault's entries, to tell one sign-in: nobody outside times it")
    private static Instant earliestWithSameValues(Entry shown, @Nullable Entry... more) {
        String hash = shown.session().valuesHash();
        Instant first = shown.since();
        for (Entry m : more) {
            if (m == null) continue;
            for (Entry l : SessionsMerge.lives(m)) if (l.session().valuesHash().equals(hash) && l.since().isBefore(first)) first = l.since();
        }
        return first;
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
    static Bundle bundleOf(String machine, Instant at, Map<String, Entry> entries) {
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

    static Map<String, Entry> parsed(Bundle b) {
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
        Instant removed = e.removed();
        if (!s.gone() && removed != null) n.put("removed", removed.toString());
        if (!e.others().isEmpty()) {
            var others = n.putArray("others");
            for (Entry o : e.others()) others.add(entry(new Entry(o.session(), o.since())));
        }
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

    /**
     * One key from the account: its entry, met with the removal and the other sign-ins it says it holds (each read alone,
     * a live one of the same key only), so it stands as {@link SessionsMerge} would leave it; null for what isn't one.
     */
    private static @Nullable Entry parse(JsonNode n) {
        Entry e = alone(n);
        if (e == null || e.session().gone()) return e;
        try {
            if (n.path("removed").isTextual()) e = SessionsMerge.meet(e, Entry.gone(e.session().key(), Instant.parse(n.get("removed").asText())));
        } catch (DateTimeParseException ex) {
            return null;
        }
        // Refused whole, never cut: which ones a cut kept would hang on the order the writer listed them in, so two
        // computers reading the same key would hold different sign-ins and the merge would no longer agree everywhere.
        // Refused, the key reads as if the account didn't have it, the same on every computer.
        if (n.path("others").size() > MAX_OTHERS) return null;
        for (JsonNode o : n.path("others")) {
            Entry other = alone(o);
            if (other != null && !other.session().gone() && other.session().key().equals(e.session().key())) e = SessionsMerge.meet(e, other);
        }
        return e;
    }

    private static @Nullable Entry alone(@Nullable JsonNode n) {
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
        } catch (DateTimeParseException e) {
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
            if (!Objects.equals(json, Settings.get().getString(setting))) Settings.get().set(setting, json);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
