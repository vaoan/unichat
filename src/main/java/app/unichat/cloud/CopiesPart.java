package app.unichat.cloud;

import app.unichat.support.CopyName;
import app.unichat.support.PathParts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The favourite stickers' and GIFs' own copies, so another computer shows and sends a favourite it never fetched: its
 * address is on the server of the computer that saved it, which no other one has ({@link CloudInputs.Copies}). Each copy
 * is a file of its own under {@link #DIR}, listed in {@link #INDEX}. Each round a copy here that the account lacks goes
 * up; one the account has of a favourite here without a copy comes down; and one of no favourite any more goes from the
 * account (the library's part ran first, so the favourites are the merged ones). Two computers writing the list at once
 * lose nothing for long: a copy left out goes up again next round. Only a name a copy has here ({@link CopyName}) of a
 * favourite here ever becomes a file, at most {@link #MAX_BYTES} long.
 */
final class CopiesPart implements AccountPart {
    static final String DIR = "Unichat/Library";
    static final String INDEX = DIR + "/copies.json";
    /** The largest copy taken (a favourite GIF is a few megabytes). */
    static final long MAX_BYTES = 32L << 20;
    private static final ObjectMapper JSON = new ObjectMapper();

    private final CloudInputs.Copies copies;
    private @Nullable String seenStamp;
    private Set<String> seen = Set.of();

    CopiesPart(CloudInputs.Copies copies) {
        this.copies = copies;
    }

    @Override
    public synchronized SyncedPart.Action sync(Storage dav, Instant now) throws IOException {
        Set<String> wanted = copies.wanted().get();
        Set<String> here = here(wanted);
        String stamp = dav.stamp(INDEX);
        Set<String> listed = stamp == null ? Set.of() : stamp.equals(seenStamp) ? seen : list(dav);
        Set<String> kept = new TreeSet<>();
        Set<String> came = new TreeSet<>();
        try {
            for (String name : listed) {
                if (!wanted.contains(hash(name))) {
                    dav.delete(DIR + "/" + name); // of no favourite any more
                    continue;
                }
                kept.add(name);
                if (here.contains(name) || hasCopy(name)) continue;
                if (fetch(dav, name)) came.add(name);
            }
        } finally {
            // once a round, each window drawing them again once; even when the round fails after some came (never again after)
            if (!came.isEmpty()) copies.arrived().accept(Set.copyOf(came));
        }
        boolean up = false;
        for (String name : here) {
            if (kept.contains(name)) continue;
            Path file = copies.folder().resolve(name);
            dav.mkdirs(DIR);
            dav.put(DIR + "/" + name, file);
            kept.add(name);
            up = true;
        }
        if (stamp == null && kept.isEmpty()) return SyncedPart.Action.NOTHING;
        if (!kept.equals(listed)) {
            dav.mkdirs(DIR);
            ArrayNode list = JSON.createArrayNode();
            kept.forEach(list::add);
            dav.put(INDEX, JSON.writeValueAsBytes(JSON.createObjectNode().put("version", 1).set("copies", list)));
            stamp = dav.stamp(INDEX);
        }
        seenStamp = stamp;
        seen = Set.copyOf(kept);
        return up ? SyncedPart.Action.UPLOAD : !came.isEmpty() ? SyncedPart.Action.ADOPT : SyncedPart.Action.NOTHING;
    }

    /** The copies here of a favourite here, by name. */
    private Set<String> here(Set<String> wanted) throws IOException {
        Path dir = copies.folder();
        if (!Files.isDirectory(dir)) return Set.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(Files::isRegularFile).map(PathParts::name)
                .filter(n -> CopyName.is(n) && wanted.contains(hash(n))).collect(Collectors.toCollection(TreeSet::new));
        }
    }

    /** Whether this favourite has a copy here by another name (another extension: one fetched here meanwhile). */
    private boolean hasCopy(String name) throws IOException {
        String h = hash(name);
        Path dir = copies.folder();
        if (!Files.isDirectory(dir)) return false;
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(PathParts::name).anyMatch(n -> CopyName.is(n) && hash(n).equals(h));
        }
    }

    /** {@code name} brought down, whole or not at all. */
    private boolean fetch(Storage dav, String name) throws IOException {
        Path dir = Files.createDirectories(copies.folder());
        Path tmp = dir.resolve(name + ".download");
        try {
            if (!dav.get(DIR + "/" + name, tmp, MAX_BYTES)) return false;
            Path to = dir.resolve(name);
            // the storage writes the temp itself: only the rename is ours
            Files.move(tmp, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); // lesson-ok: atomic-move
            return true;
        } catch (Storage.TooLarge e) {
            return false; // not a copy of ours: left there, never here
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static String hash(String name) {
        String h = CopyName.hash(name);
        return h == null ? "" : h;
    }

    /** The account's list, or none when it's larger than any list of ours. */
    private static Set<String> list(Storage dav) throws IOException {
        try {
            return read(dav.get(INDEX, EntriesPart.MAX_BYTES));
        } catch (Storage.TooLarge e) {
            return Set.of();
        }
    }

    /** The names listed, each one of ours; nothing from what isn't the list. */
    private static Set<String> read(byte @Nullable [] data) {
        Set<String> out = new TreeSet<>();
        if (data == null) return out;
        try {
            for (JsonNode n : JSON.readTree(data).path("copies")) {
                if (n.isTextual() && CopyName.is(n.asText())) out.add(n.asText());
            }
        } catch (IOException | RuntimeException e) {
            out.clear();
        }
        return out;
    }

    /**
     * The copies and their list found plain in the account, to move into the vault once it opens ({@code VaultMove}):
     * only names of ours. Turned off, nothing comes out: each computer puts its own copies back plain at its next round.
     */
    static List<String> plainFiles(Storage plain) throws IOException {
        List<String> out = new ArrayList<>();
        for (String name : plain.list(DIR)) {
            if (CopyName.is(name) || name.equals(INDEX.substring(DIR.length() + 1))) out.add(DIR + "/" + name);
        }
        return out;
    }

    @Override
    public synchronized boolean holds(String path, byte[] plain) {
        return path.equals(INDEX) && read(plain).equals(seen);
    }

    @Override
    public synchronized void unseen() {
        seenStamp = null;
    }
}
