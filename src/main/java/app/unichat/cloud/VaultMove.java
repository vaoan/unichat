package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.Hashes;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Moving in: what Unichat kept plain in the account before the vault (its files under {@code Settings}, every computer's
 * texts under {@code Texts}) goes into the vault, and each plain copy is deleted only once its sealed copy reads back
 * holding all of it. Run every round the vault is open here, so it's idempotent: nothing plain, nothing to do. Media never.
 * <p>
 * Each computer of the vault (one with a computer slot) is the only writer of its sealed texts ({@link TextSync} sends
 * them all again when the vault opens there): its plain ones are only let go once its sealed copy is as long. The texts
 * of a computer without a slot (before the vault, or still on a Unichat without it) have no other writer there: they're
 * brought in here.
 * <p>
 * Once this computer's move is done ({@link #MOVED_AT}), a plain file of a computer without a slot, or a settings file,
 * is a stray: a computer of the person's still running a Unichat without the vault. Its texts still come in (nothing is
 * lost) but its settings never; it's named, and its plain files go only once none has changed for {@link #QUIET}, so they
 * aren't deleted and sent again round after round. Names from the account are untrusted: only ours (a machine's UUID, a
 * file {@link TextSync} makes, an {@code unichat-<part>.json}) are touched.
 */
final class VaultMove {
    // Machine-only markers: when this computer's move was done, since when no stray changed, and what the strays'
    // files were then (their stamps' hash): kept here, so a restart doesn't make them look new.
    static final String MOVED_AT = "cloud.vault.movedAt";
    static final String QUIET_SINCE = "cloud.vault.strayQuietSince";
    static final String STRAYS_SEEN = "cloud.vault.straySeen";

    static final Duration QUIET = Duration.ofDays(1);
    /**
     * The machines sending plain texts when the move started, one list inside the vault (sealed: only a key holder writes
     * it): only their folders are ever taken in, by any computer of the vault. Never under {@link #SETTINGS_DIR}, where a
     * part that doesn't open reads as none and a plain file of ours is moved in.
     */
    static final String SENDERS = CloudAccount.ROOT + "/Log/senders.json";
    /** The vault whose list of {@link #SENDERS} this computer has read or written (machine-only): one gone since is told. */
    static final String KNOWN = "cloud.vault.sendersKnown";
    /**
     * The vault made here, whose list of {@link #SENDERS} this computer is to write (machine-only, until it's written):
     * the one that made it moves first; a later one finding no list was handed a vault without it, and takes nothing in.
     */
    static final String RECORD = "cloud.vault.recordSenders";
    private static final com.fasterxml.jackson.databind.ObjectMapper JSON = new com.fasterxml.jackson.databind.ObjectMapper();
    static final String SETTINGS_DIR = CloudAccount.SETTINGS_DIR;

    private VaultMove() {}

    /** A computer still sending plain, and when it last did: its settings' own time, or when its texts were found changed. */
    record Stray(String machine, Instant seen) {}

    /**
     * What a round did: the plain paths it removed, the computers still sending plain (by machine), the first failure (or
     * null), and the plain files of parts only the vault carries (put in through the account: never used, the person's
     * to delete).
     */
    record Result(List<String> moved, List<Stray> strays, @Nullable String error, List<String> planted) {}

    /**
     * What a pass does: moving in (each file comes in where the vault lacks it, and goes once held), taking a stray's
     * texts in (nothing deleted, its settings untouched), or dropping a stray's plain files (its texts held first; its
     * settings, never taken, simply go).
     */
    private enum Pass { MOVE, TAKE, DROP }

    /**
     * What's plain of ours in the account: the settings files' paths, the text files' names of each computer without a
     * slot that was sending plain when the move started, those of each computer of the vault (left from before it opened
     * the vault there), and those of any other folder (put in through the account, or a computer that came later: named,
     * never taken); and the favourites' own copies and their list ({@link CopiesPart}), moved in as a settings file is.
     */
    private record Found(List<String> settings, List<String> copies, Map<String, List<String>> texts, Map<String, List<String>> ofTheVault,
                         Map<String, List<String>> unknown, List<String> sealedOnly) {
        boolean none() {
            return settings.isEmpty() && copies.isEmpty() && texts.isEmpty() && unknown.isEmpty() && sealedOnly.isEmpty();
        }
    }

    /** What a round removed, and the first thing that failed; and the vault moved into. */
    private static final class Tally {
        final List<String> moved = new ArrayList<>();
        final String vault;
        @Nullable String error;
        List<String> planted = List.of();

        Tally(String vault) {
            this.vault = vault;
        }

        boolean failed(IOException e) {
            said(Errors.message(e));
            return false;
        }

        /** The round's first trouble, told in the status. */
        void said(String why) {
            if (error == null) error = why;
        }

        Result result(List<Stray> strays) {
            return new Result(moved, strays, error, planted);
        }
    }

    /** A vault other than the one moved into: everything about the move starts again. */
    static void forget() {
        Settings s = Settings.get();
        for (String k : new String[] {MOVED_AT, QUIET_SINCE, STRAYS_SEEN, KNOWN}) {
            if (s.getString(k) != null) s.set(k, null);
        }
    }

    /**
     * One round of it, with the vault open: {@code sealed} is the vault ({@code vaultId}) over {@code plain}. A file that fails stays plain
     * for the next round (the first failure is the result's error); only a listing that fails stops it.
     */
    static Result run(Storage plain, Storage sealed, String vaultId, Instant now) throws IOException {
        Settings s = Settings.get();
        Tally t = new Tally(vaultId);
        Found found = find(plain, sealed, t);
        t.planted = found.sealedOnly();
        boolean let = true;
        for (Map.Entry<String, List<String>> m : found.ofTheVault().entrySet()) {
            try {
                let &= letGo(plain, sealed, m.getKey(), m.getValue(), t);
            } catch (IOException e) {
                let = t.failed(e);
            }
        }
        if (s.getString(MOVED_AT) == null) {
            if (carry(plain, sealed, found, Pass.MOVE, t) && let) s.set(MOVED_AT, now.toString());
            return t.result(List.of());
        }
        if (found.none()) {
            s.set(QUIET_SINCE, null);
            s.set(STRAYS_SEEN, null);
            return t.result(List.of());
        }
        String seen = signature(plain, found);
        Instant quiet = instant(s.getString(QUIET_SINCE));
        if (quiet == null || !seen.equals(s.getString(STRAYS_SEEN))) {
            quiet = now; // something new from a stray: a day from now, and what it wrote comes in
            s.set(QUIET_SINCE, now.toString());
            s.set(STRAYS_SEEN, seen);
            carry(plain, sealed, found, Pass.TAKE, t);
        }
        if (now.isBefore(quiet.plus(QUIET))) return t.result(strays(plain, found, quiet));
        carry(plain, sealed, found, Pass.DROP, t);
        Found left = find(plain, sealed, t);
        t.planted = left.sealedOnly();
        if (left.none()) {
            s.set(QUIET_SINCE, null);
            s.set(STRAYS_SEEN, null);
            return t.result(List.of());
        }
        s.set(STRAYS_SEEN, signature(plain, left)); // what failed to go is no news: the next round tries it again
        return t.result(strays(plain, left, quiet));
    }

    /** Each stray's name in the vault (its computer slot's label), "" for a computer that has none there. */
    static Map<String, String> names(Storage plain, List<Stray> strays) throws IOException {
        Map<String, String> labels = Vault.computers(plain);
        Map<String, String> out = new LinkedHashMap<>();
        for (Stray stray : strays) out.put(stray.machine(), labels.getOrDefault(stray.machine(), ""));
        return out;
    }

    /** The vault's computers are read only when some texts are plain: nothing plain costs no more than the listings. */
    private static Found find(Storage plain, Storage sealed, Tally t) throws IOException {
        List<String> settings = new ArrayList<>();
        List<String> sealedOnly = new ArrayList<>();
        for (String name : plain.list(SETTINGS_DIR)) {
            // Only the parts' own files: no other name there is moved or deleted. A part only the vault carries was never
            // plain: one there was put in through the account, never taken in nor deleted, its writer named.
            CloudSync.Part part = CloudSync.Part.of(name);
            if (part != null) (part.plain() ? settings : sealedOnly).add(SETTINGS_DIR + "/" + name);
        }
        Map<String, List<String>> texts = new TreeMap<>();
        Map<String, List<String>> ofTheVault = new TreeMap<>();
        Map<String, List<String>> unknown = new TreeMap<>();
        for (String machine : plain.list(TextSync.ROOT)) {
            if (!Ids.ours(machine)) continue;
            List<String> names = new ArrayList<>();
            for (String name : plain.list(TextSync.ROOT + "/" + machine)) {
                if (name.equals(TextIndex.NAME) || TextIndex.FILE.matcher(name).matches()) names.add(name);
            }
            if (!names.isEmpty()) texts.put(machine, names);
        }
        if (!texts.isEmpty()) {
            Set<String> computers = Vault.computers(plain).keySet();
            for (String machine : computers) {
                List<String> names = texts.remove(machine);
                if (names != null) ofTheVault.put(machine, names);
            }
        }
        // Recorded on the first pass, nothing plain or not; read only when some texts are plain.
        boolean recording = t.vault.equals(Settings.get().getString(RECORD));
        Set<String> senders = texts.isEmpty() && !recording ? Set.of() : senders(sealed, recording, texts.keySet(), t);
        for (String machine : List.copyOf(texts.keySet())) {
            if (!senders.contains(machine)) unknown.put(machine, texts.remove(machine));
        }
        return new Found(settings, CopiesPart.plainFiles(plain), texts, ofTheVault, unknown, sealedOnly);
    }

    /**
     * The machines sending plain texts when the move started: the vault's list, written once by the computer that made
     * the vault, the first time its move runs (from {@code now}, those without a slot found then). Only those were ever
     * the person's, so only theirs come in. No list and not this computer's to write: none (the account can delete it,
     * never write one); one that doesn't open, or gone once known here, is never written again, and is told.
     */
    private static Set<String> senders(Storage sealed, boolean mine, Set<String> now, Tally t) throws IOException {
        Settings s = Settings.get();
        byte[] file;
        try {
            file = sealed.get(SENDERS);
        } catch (SealedStorage.Damaged e) {
            file = new byte[0];
        }
        Set<String> kept = machines(file);
        if (file == null && mine) {
            sealed.mkdirs(SENDERS.substring(0, SENDERS.lastIndexOf('/')));
            sealed.put(SENDERS, JSON.writeValueAsBytes(new TreeSet<>(now)));
            kept = machines(sealed.get(SENDERS));
        }
        if (kept == null) {
            if (file != null || t.vault.equals(s.getString(KNOWN))) t.said(app.unichat.support.I18n.t("cloud.error.vaultSendersDamaged"));
            return Set.of();
        }
        if (!t.vault.equals(s.getString(KNOWN))) s.set(KNOWN, t.vault);
        if (mine) s.set(RECORD, null); // written, or another computer of the vault's was first: adopted
        return kept;
    }

    /** The machine ids in a list of {@link #SENDERS}; null for none, or what isn't one (only ids of ours are kept). */
    private static @Nullable Set<String> machines(byte @Nullable [] json) {
        if (json == null) return null;
        try {
            com.fasterxml.jackson.databind.JsonNode n = JSON.readTree(json);
            if (n == null || !n.isArray()) return null;
            Set<String> out = new TreeSet<>();
            for (com.fasterxml.jackson.databind.JsonNode m : n) if (m.isTextual() && Ids.ours(m.asText())) out.add(m.asText());
            return out;
        } catch (IOException e) {
            return null;
        }
    }

    /** One pass over what's plain; whether all of it was done. */
    private static boolean carry(Storage plain, Storage sealed, Found found, Pass pass, Tally t) {
        boolean all = true;
        boolean delete = pass != Pass.TAKE;
        for (String path : java.util.stream.Stream.concat(found.settings().stream(), found.copies().stream()).toList()) {
            if (pass == Pass.TAKE) continue;
            try {
                all &= pass == Pass.DROP ? deleteIfSame(plain, path, plain.stamp(path), t) : settingIn(plain, sealed, path, t);
            } catch (IOException e) {
                all = t.failed(e);
            }
        }
        for (Map.Entry<String, List<String>> m : found.texts().entrySet()) {
            try {
                all &= textsIn(plain, sealed, m.getKey(), m.getValue(), delete, t);
            } catch (IOException e) {
                all = t.failed(e);
            }
        }
        return all;
    }

    /**
     * A settings file moving in: copied only where the vault has none (the round already wrote its own parts, newer);
     * the plain one goes once the vault's opens.
     */
    private static boolean settingIn(Storage plain, Storage sealed, String path, Tally t) throws IOException {
        String stamp = plain.stamp(path);
        byte[] mine = stamp == null ? null : plain.get(path, CopiesPart.MAX_BYTES);
        if (mine == null) return false; // gone meanwhile: the next round looks again
        byte[] kept = sealed.get(path);
        if (kept == null) {
            sealed.mkdirs(path.substring(0, path.lastIndexOf('/')));
            sealed.put(path, mine);
            kept = sealed.get(path);
        }
        return kept != null && deleteIfSame(plain, path, stamp, t);
    }

    /**
     * A computer of the vault's plain texts, left from before: never written here. Each goes once its sealed copy, as its
     * computer sent it, reads back as long; its plain index last, once all of them went. Whether all of them went.
     */
    private static boolean letGo(Storage plain, Storage sealed, String machine, List<String> names, Tally t) throws IOException {
        String folder = TextSync.ROOT + "/" + machine;
        String indexPath = folder + "/" + TextIndex.NAME;
        String indexStamp = plain.stamp(indexPath);
        Map<String, Long> theirs = TextIndex.read(indexStamp == null ? null : plain.get(indexPath));
        Map<String, Long> held = TextIndex.read(sealed.get(indexPath));
        boolean all = true;
        for (String name : names) {
            if (name.equals(TextIndex.NAME)) continue;
            Long size = theirs.get(name);
            Long have = held.get(name);
            if (have == null || (size != null && have < size)) { // not sent sealed yet: nothing is read until it is
                all = false;
                continue;
            }
            try {
                String path = folder + "/" + name;
                String stamp = plain.stamp(path);
                byte[] mine = stamp == null ? null : plain.get(path);
                byte[] kept = mine == null ? null : sealed.get(path);
                all &= mine != null && kept != null && kept.length >= mine.length && deleteIfSame(plain, path, stamp, t);
            } catch (IOException e) {
                all = t.failed(e);
            }
        }
        return all && (indexStamp == null || deleteIfSame(plain, indexPath, indexStamp, t));
    }

    /**
     * A computer without a slot's texts: each file the vault's index doesn't already show as long comes in where the
     * vault's is missing or shorter (they only grow), then the vault's index learns them; with {@code delete}, each plain
     * file goes once the vault's reads back as long, and the plain index last, once all of them went.
     */
    private static boolean textsIn(Storage plain, Storage sealed, String machine, List<String> names, boolean delete, Tally t)
        throws IOException {
        String folder = TextSync.ROOT + "/" + machine;
        String indexPath = folder + "/" + TextIndex.NAME;
        String indexStamp = plain.stamp(indexPath);
        Map<String, Long> theirs = TextIndex.read(indexStamp == null ? null : plain.get(indexPath));
        Map<String, Long> held = TextIndex.read(sealed.get(indexPath));
        Map<String, Long> index = new TreeMap<>(held);
        boolean all = true;
        for (String name : names) {
            if (name.equals(TextIndex.NAME)) continue;
            Long size = theirs.get(name);
            Long have = held.get(name);
            if (!delete && size != null && have != null && have >= size) continue; // the vault already has as much
            try {
                long length = textIn(plain, sealed, folder + "/" + name, delete, t);
                if (length < 0) all = false;
                else index.merge(name, length, Math::max);
            } catch (IOException e) {
                all = t.failed(e);
            }
        }
        if (!index.equals(held)) {
            sealed.mkdirs(folder);
            sealed.put(indexPath, TextIndex.write(index));
            all &= TextIndex.read(sealed.get(indexPath)).equals(index);
        }
        if (!all || !delete || indexStamp == null) return all;
        return deleteIfSame(plain, indexPath, indexStamp, t);
    }

    /**
     * One text in, only as a new name (a plain file is never written over a sealed one: who wrote the plain one is the
     * account's to say): the vault's copy's length once it holds all of the plain one, -1 while it doesn't.
     */
    private static long textIn(Storage plain, Storage sealed, String path, boolean delete, Tally t) throws IOException {
        String stamp = plain.stamp(path);
        byte[] mine = stamp == null ? null : plain.get(path);
        if (mine == null) return -1;
        byte[] kept = sealed.get(path);
        if (kept == null) {
            sealed.mkdirs(path.substring(0, path.lastIndexOf('/')));
            sealed.put(path, mine);
            kept = sealed.get(path);
        }
        if (kept == null || kept.length < mine.length) return -1;
        return !delete || deleteIfSame(plain, path, stamp, t) ? kept.length : -1;
    }

    /**
     * Deletes the plain file unless the vault's latest recovery code isn't confirmed kept, it was written again since it
     * was read (an older computer sending a longer one), or
     * the vault moved into is gone meanwhile (turned off elsewhere: the plain copy is the only one). Asked right before
     * the delete; one request apart, a vault turned off in between still loses this copy (its writer sends its own again).
     */
    private static boolean deleteIfSame(Storage plain, String path, @Nullable String stamp, Tally t) throws IOException {
        // Its code not yet confirmed kept: this computer may be the vault's only way in, and the plain copy the only one left.
        if (t.vault.equals(Settings.get().getString(VaultActions.UNCONFIRMED))) return false;
        if (stamp == null || !stamp.equals(plain.stamp(path))) return false;
        Vault.Info now = Vault.info(plain);
        if (now == null || !now.id().equals(t.vault)) return false;
        plain.delete(path);
        t.moved.add(path);
        return true;
    }

    /** What the strays' plain files are now, without reading them: each settings file's stamp, each machine's index's and names. */
    private static String signature(Storage plain, Found found) throws IOException {
        StringBuilder b = new StringBuilder();
        for (String path : found.settings()) b.append(path).append('=').append(plain.stamp(path)).append('\n');
        for (String path : found.copies()) b.append(path).append('=').append(plain.stamp(path)).append('\n');
        for (String path : found.sealedOnly()) b.append(path).append('=').append(plain.stamp(path)).append('\n');
        for (Map.Entry<String, List<String>> m : found.texts().entrySet()) {
            String folder = TextSync.ROOT + "/" + m.getKey();
            b.append(folder).append('=').append(plain.stamp(folder + "/" + TextIndex.NAME)).append(new TreeSet<>(m.getValue())).append('\n');
        }
        return Hashes.sha256(b.toString());
    }

    /** Who sends the plain files, by machine: a settings file says who wrote it; texts are under their machine's name. */
    private static List<Stray> strays(Storage plain, Found found, Instant quiet) throws IOException {
        Map<String, Instant> seen = new TreeMap<>();
        for (String path : java.util.stream.Stream.concat(found.settings().stream(), found.sealedOnly().stream()).toList()) {
            Bundle b = Bundle.parse(plain.get(path));
            if (b != null && Ids.ours(b.machine())) seen.merge(b.machine(), b.savedAt(), (x, y) -> x.isAfter(y) ? x : y);
        }
        for (String machine : found.texts().keySet()) seen.merge(machine, quiet, (x, y) -> x.isAfter(y) ? x : y);
        for (String machine : found.unknown().keySet()) seen.merge(machine, quiet, (x, y) -> x.isAfter(y) ? x : y);
        List<Stray> out = new ArrayList<>();
        seen.forEach((m, at) -> out.add(new Stray(m, at)));
        return out;
    }

    private static @Nullable Instant instant(@Nullable String s) {
        try {
            return s == null ? null : Instant.parse(s);
        } catch (java.time.format.DateTimeParseException e) {
            return null;
        }
    }
}
