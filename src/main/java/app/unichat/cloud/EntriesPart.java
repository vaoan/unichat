package app.unichat.cloud;

import app.unichat.settings.Settings;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * One file of the account merged per entry, never replaced whole: each setting, chat flag, folder, draft, favourite…
 * carries when it was last set or removed ({@link Stamp}), so a change on one computer is never undone by an unrelated
 * change on another, and a removal sticks until something is set again after it. Each round: what changed here since the
 * last one is stamped now (kept in {@code <data>/cloud-entries-<name>.json}, so a change made before the first round of a
 * session counts as one), the account's entries are merged in ({@link Stamps#merge}: the same on every computer, in any
 * order), what won elsewhere is taken in at once ({@link EntryFamily#adopt}), and the merge goes up when the account
 * lacks any of it. A file of before ({@link Bundle}, version 1) is read as its owner's entries, all set when it was saved.
 * The file written is still one of before too ({@link Before#out}: the merge as a whole file, plus its {@code entries}
 * marked {@link #FORMAT}): a computer on a Unichat of before reads it as its own kind and takes it in, instead of
 * finding none and writing its own over it every round.
 */
final class EntriesPart implements AccountPart {
    /** Marks a file holding entries ({@code "format"}); a {@link Bundle} of before has none. */
    static final int FORMAT = 2;
    /** The largest file of the account's read: far more than any person's choices, far less than fills the memory. */
    static final long MAX_BYTES = 16L << 20;
    /** Marks a base agreed by this part ({@link Stamps#hash}), told apart from a whole file's ({@link Bundle#hash}). */
    static final String BASE_KIND = "e:";
    private static final ObjectMapper JSON = new ObjectMapper();

    private final String remotePath;
    private final String baseKey;
    private final Path stateFile;
    private final List<EntryFamily> families;
    private final Before before;
    /** What this computer holds of the merge, and what it held when last seen; read once, from its file. */
    private @Nullable State state;
    /** The account's file when last seen, and its entries: while it's the same, nothing is downloaded. */
    private @Nullable String seenStamp;
    private Map<String, Stamp> lastAccount = Map.of();

    /**
     * The part as a whole file of before ({@link Bundle}) holds it.
     *
     * @param here this computer's part as a file of before would hold it: what a base agreed then is compared with, once
     * @param in   a file of before's entries, under their keys in this part
     * @param out  the merge's values (under their keys) as a file of before, for a computer on a Unichat of before
     */
    record Before(Function<Instant, Bundle> here, Function<Bundle, Map<String, JsonNode>> in, Function<Map<String, JsonNode>, Bundle> out) {}

    /** {@code fresh}: made this round, on a computer new to the account, which takes what the account has. */
    private record State(Map<String, Stamp> entries, Map<String, JsonNode> seen, boolean fresh) {
        State(Map<String, Stamp> entries, Map<String, JsonNode> seen) {
            this(entries, seen, false);
        }
    }

    /** What the families hold now: their entries, and which of their keys are known here. */
    private record Here(Map<String, JsonNode> values, Map<String, EntryFamily> ready) {
        boolean has(String key) {
            return ready.containsKey(tag(key));
        }

        boolean knows(String key) {
            EntryFamily f = ready.get(tag(key));
            if (f == null) return false;
            String own = f.own(key);
            return own != null && f.knows().test(own);
        }
    }

    /** @param name its base's name ({@code cloud.base.<name>}) and its file's here */
    EntriesPart(String remotePath, String name, Path dataDir, List<EntryFamily> families, Before before) {
        this.remotePath = remotePath;
        this.baseKey = "cloud.base." + name;
        this.stateFile = dataDir.resolve("cloud-entries-" + name + ".json");
        this.families = List.copyOf(families);
        this.before = before;
    }

    @Override
    public synchronized SyncedPart.Action sync(Storage dav, Instant now) throws IOException {
        Here here = here();
        State st = state(here, now);
        Map<String, Stamp> entries = Stamps.noted(st.entries(), st.seen(), here.values(), here::knows, now);
        String stamp = dav.stamp(remotePath);
        Map<String, Stamp> theirs = stamp == null ? Map.of() : stamp.equals(seenStamp) ? lastAccount : fetch(dav, now);
        Map<String, Stamp> mine = new TreeMap<>(entries);
        Map<String, Stamp> account = new TreeMap<>(theirs);
        java.util.SortedSet<String> keys = new TreeSet<>(entries.keySet());
        keys.addAll(theirs.keySet());
        for (String k : keys) {
            Stamp t = theirs.get(k);
            Stamp s = t == null ? java.util.Objects.requireNonNull(entries.get(k), "a key of either side")
                : st.fresh() ? t : Stamp.later(entries.get(k), t);
            mine.put(k, s);
            account.put(k, s);
        }
        Map<String, @Nullable JsonNode> taken = changes(mine, here);
        boolean adopted = adopt(taken);
        boolean up = stamp == null || !Stamps.hash(account).equals(Stamps.hash(theirs));
        if (up) {
            dav.mkdirs(remotePath.substring(0, remotePath.lastIndexOf('/')));
            dav.put(remotePath, file(account, now));
            stamp = dav.stamp(remotePath);
            }
        seenStamp = stamp;
        lastAccount = account;
        Settings.get().set(baseKey, BASE_KIND + Stamps.hash(account));
        save(new State(mine, seen(st.seen(), here, taken)));
        return up ? SyncedPart.Action.UPLOAD : adopted ? SyncedPart.Action.ADOPT : SyncedPart.Action.NOTHING;
    }

    /** What stands in the merge and isn't so here: what to take in (null: remove), for families that can say. */
    private static Map<String, @Nullable JsonNode> changes(Map<String, Stamp> mine, Here here) {
        Map<String, @Nullable JsonNode> out = new TreeMap<>();
        mine.forEach((k, s) -> {
            if (!here.has(k)) return;
            JsonNode now = here.values().get(k);
            if (Stamps.same(s.value(), now) || (s.gone() && !here.knows(k))) return;
            out.put(k, s.value());
        });
        return out;
    }

    /** {@code changes} handed to each family, under its own keys; whether anything changed here. */
    private boolean adopt(Map<String, @Nullable JsonNode> changes) {
        boolean any = false;
        for (EntryFamily f : families) {
            Map<String, @Nullable JsonNode> its = new TreeMap<>();
            changes.forEach((k, v) -> {
                String own = f.own(k);
                if (own != null) its.put(own, v);
            });
            if (!its.isEmpty() && f.adopt().test(its)) any = true;
        }
        return any;
    }

    /**
     * What's seen here from now on: as it was read at the round's start, for every key a family can say of,
     * and what was {@code taken} in as it came. Never read again after taking in: a change made here meanwhile is one
     * the next round notes, and what a family left out of what came (a list's cap) is a removal it notes, so every
     * computer ends agreeing instead of taking it in every round.
     */
    private static Map<String, JsonNode> seen(Map<String, JsonNode> was, Here here, Map<String, @Nullable JsonNode> taken) {
        Map<String, JsonNode> out = new TreeMap<>(was);
        java.util.SortedSet<String> keys = new TreeSet<>(was.keySet());
        keys.addAll(here.values().keySet());
        for (String k : keys) {
            if (!here.has(k)) continue;
            JsonNode v = here.values().get(k);
            if (v != null) out.put(k, v);
            else if (here.knows(k)) out.remove(k);
        }
        taken.forEach((k, v) -> {
            if (!here.knows(k)) return; // a chat not here: what came for it says nothing of what's here
            if (v == null) out.remove(k);
            else out.put(k, v);
        });
        return out;
    }

    private Here here() {
        Map<String, JsonNode> values = new TreeMap<>();
        Map<String, EntryFamily> ready = new TreeMap<>();
        for (EntryFamily f : families) {
            Map<String, JsonNode> mine = f.tagged();
            if (mine == null) continue;
            ready.put(f.tag(), f);
            values.putAll(mine);
        }
        return new Here(values, ready);
    }

    private static String tag(String key) {
        List<String> parts = Stamps.parts(key);
        return parts.isEmpty() ? "" : parts.getFirst();
    }

    /**
     * What this computer holds, from its file; without one (a Unichat from before, or a computer new to the account),
     * what's here now, stamped as a base agreed before says: the same as agreed is as old as can be (what the account
     * has wins); changed since, it's now; nothing agreed yet (new to the account), it takes what the account has.
     */
    private State state(Here here, Instant now) {
        if (state != null) return state;
        State read = load();
        if (read == null) {
            String base = Settings.get().getString(baseKey);
            Instant at = base == null || agreedBefore(base, now) ? Instant.EPOCH : now;
            Map<String, Stamp> entries = new TreeMap<>();
            here.values().forEach((k, v) -> entries.put(k, new Stamp(v, at)));
            read = new State(entries, here.values(), base == null);
        }
        state = read;
        return read;
    }

    private boolean agreedBefore(String base, Instant now) {
        if (base.startsWith(BASE_KIND)) return true; // this part's own, its file lost: what the account has wins
        Bundle b = before.here().apply(now);
        return base.equals(b.hash()) || base.equals(b.legacyHash());
    }

    /**
     * The account's entries: none when its file is larger than {@link #MAX_BYTES}, holds more than {@link Stamps#MAX}
     * entries or isn't one of ours. This computer's then goes up in its place, instead of the part stopping for good.
     */
    private Map<String, Stamp> fetch(Storage dav, Instant now) throws IOException {
        try {
            return read(dav.get(remotePath, MAX_BYTES), now);
        } catch (Storage.TooLarge | Stamps.TooMany e) {
            System.err.println("Cloud: " + remotePath + " is not one of ours (" + e.getClass().getSimpleName() + "): this computer's goes in its place");
            return Map.of();
        }
    }

    /** The account's entries in {@code data}: this part's file, or a file of before as its entries, or none. */
    Map<String, Stamp> read(byte @Nullable [] data, Instant now) throws IOException {
        JsonNode n;
        try {
            n = data == null ? null : JSON.readTree(data);
        } catch (IOException e) {
            return Map.of(); // not a file of ours: this computer's goes up in its place
        }
        if (n == null || !n.isObject()) return Map.of();
        if (ours(n)) return Stamps.read(n.path("entries"), now.plus(app.unichat.support.OtherClocks.AHEAD));
        Bundle old = Bundle.parse(data);
        if (old == null || old.savedAt().isAfter(now.plus(app.unichat.support.OtherClocks.AHEAD))) return Map.of();
        Map<String, Stamp> out = new TreeMap<>();
        before.in().apply(old).forEach((k, v) -> out.put(k, new Stamp(v, old.savedAt())));
        return out;
    }

    private static boolean ours(JsonNode n) {
        return n.path("format").asInt() == FORMAT && n.path("entries").isObject();
    }

    /** The entries of a file of this kind, or null for any other (a file of before, or not one of ours). */
    static @Nullable Map<String, Stamp> entriesOf(byte[] data) throws IOException {
        JsonNode n;
        try {
            n = JSON.readTree(data);
        } catch (IOException e) {
            return null;
        }
        return n != null && ours(n) ? Stamps.read(n.path("entries"), Instant.now().plus(app.unichat.support.OtherClocks.AHEAD)) : null;
    }

    /** The account's file holding {@code entries}: the merge as a file of before ({@link Before#out}) with its entries. */
    private byte[] file(Map<String, Stamp> entries, Instant now) throws IOException {
        Bundle whole = before.out().apply(Stamps.live(entries));
        return withEntries(Bundle.of(Cloud.machine(), now, whole.settings(), whole.preferences()).toBytes(), entries);
    }

    /** {@code file} (a file of this kind) with {@code entries} in place of its own: two copies met ({@code CloudNames}). */
    static byte[] withEntries(byte[] file, Map<String, Stamp> entries) throws IOException {
        ObjectNode n = (ObjectNode) JSON.readTree(file);
        n.put("format", FORMAT);
        n.set("entries", Stamps.json(entries));
        return JSON.writeValueAsBytes(n);
    }

    @Override
    public synchronized boolean holds(String path, byte[] plain) {
        if (!path.equals(remotePath)) return false;
        String base = Settings.get().getString(baseKey);
        try {
            JsonNode n = JSON.readTree(plain);
            return base != null && n != null && ours(n)
                && base.equals(BASE_KIND + Stamps.hash(Stamps.read(n.path("entries"), null)));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    @Override
    public synchronized void unseen() {
        seenStamp = null;
    }

    private @Nullable State load() {
        if (!Files.isRegularFile(stateFile)) return null;
        try {
            JsonNode n = JSON.readTree(stateFile.toFile());
            Map<String, JsonNode> seen = new TreeMap<>();
            n.path("seen").properties().forEach(e -> seen.put(e.getKey(), e.getValue()));
            return new State(Stamps.read(n.path("entries"), null), seen);
        } catch (IOException | RuntimeException e) {
            System.err.println("Cloud: " + stateFile.getFileName() + " not read: " + e.getClass().getSimpleName());
            return null;
        }
    }

    private void save(State s) throws IOException {
        state = s;
        ObjectNode n = JSON.createObjectNode().put("version", 1);
        n.set("entries", Stamps.json(s.entries()));
        ObjectNode seen = n.putObject("seen");
        s.seen().forEach(seen::set);
        SafeFile.replace(stateFile, JSON.writeValueAsBytes(n), true);
    }
}
