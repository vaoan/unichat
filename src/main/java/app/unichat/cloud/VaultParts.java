package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Whether the vault is open on this computer this round, and what only the vault carries: the person's secrets
 * ({@link Settings#vaultSecrets}), the pinned messages and the transcripts of voice notes. Their paths are logical ones,
 * which {@link SealedStorage} keeps inside the vault; they never go up plain.
 */
final class VaultParts {
    // This computer's hold on the vault (machine-only, as every cloud. key): its id, its slot's key, its X25519 key.
    static final String ID = app.unichat.settings.KeptSecrets.VAULT_HELD;
    static final String KEY = "cloud.vault.key";
    static final String PRIVATE = "cloud.vault.private";

    /** "Seguir sin la bóveda en este equipo": never asked again, nothing personal sent, everything entered by hand. */
    static final String DECLINED = "cloud.vault.declined";
    /**
     * The vault this computer last found in the account, in any state (machine-only): its file gone with none held here
     * (declined, or never opened) is no sign it was turned off either, so nothing goes plain until the person says.
     */
    static final String SEEN = "cloud.vault.seen";
    /**
     * The vault this computer was told to forget ("Olvidar la bóveda en este equipo", machine-only): the account's own way
     * in doesn't open it here by itself again; a way in the person uses does.
     */
    static final String FORGOTTEN = "cloud.vault.forgotten";
    /** The vault and generation whose account way in a round found or wrote here: not looked for again until another. */
    private static volatile @Nullable String accountThere;
    /** Whether the account's own way in opens the vault here by itself and is written back (false: a seam the tests of a locked vault use). */
    static volatile boolean accountOpens = true; // NOPMD: MutableStaticState, a seam tests swap
    static final String SECRETS_FILE = CloudSync.Part.SECRETS.path();
    static final String PINNED_FILE = CloudSync.Part.PINNED.path();
    static final String TRANSCRIPTS_FILE = CloudSync.Part.TRANSCRIPTS.path();
    static final String PINNED = "pinned-messages.json";
    /** A transcript's file as {@code stt.Transcripts} names it (the audio's SHA-256): no other name from the account becomes a path. */
    private static final Pattern TRANSCRIPT = Pattern.compile("[0-9a-f]{64}\\.txt");

    private final List<AccountPart> parts;
    private final MergedPart transcripts;
    private final Computers computers;
    private final SessionsPart sessions;

    /**
     * @param personal what only the vault carries, as the app hands it
     * @param dataDir this computer's data folder, where the sessions it holds are kept ({@link SessionsPart#FILE})
     */
    VaultParts(CloudInputs.Personal personal, Path dataDir, List<EntryFamily> written) {
        Supplier<byte[]> pins = personal.pins();
        Consumer<byte[]> adoptPins = personal.adoptPins();
        Path folder = personal.transcripts();
        this.computers = new Computers(personal.signedHere());
        this.sessions = new SessionsPart(dataDir.resolve(SessionsPart.FILE), personal.sessions(), personal.sessionsArrived());
        // Merged: a key only this computer had stays, and goes up next round.
        SyncedPart secrets = SyncedPart.merged(SECRETS_FILE, "secrets",
            now -> Bundle.of(Cloud.machine(), now, Settings.get().vaultSecrets(), null),
            theirs -> Settings.get().adoptVaultSecrets(theirs.settings()));
        // Merged per chat and message: a pin made on one computer and one taken away on another both stand.
        EntriesPart pinned = new EntriesPart(PINNED_FILE, "pinned", dataDir, List.of(PinEntries.family(pins, adoptPins)), new EntriesPart.Before(
            now -> Bundle.of(Cloud.machine(), now, Map.of(PINNED, new String(pins.get(), StandardCharsets.UTF_8)), null), PinEntries::tagged,
            live -> Bundle.of(Cloud.machine(), Instant.EPOCH, PinEntries.whole(live), null)));
        // What the person wrote (drafts, what the AI learned from): never plain in the account. New: no Unichat of before has it.
        EntriesPart wrote = new EntriesPart(CloudSync.Part.WRITTEN.path(), "written", dataDir, written, new EntriesPart.Before(
            now -> Bundle.of(Cloud.machine(), now, Map.of(), null), old -> Map.of(), live -> Bundle.of(Cloud.machine(), Instant.EPOCH, Map.of(), null)));
        this.parts = written.isEmpty() ? List.of(secrets, pinned, sessions.part()) : List.of(secrets, pinned, sessions.part(), wrote);
        this.transcripts = new MergedPart(TRANSCRIPTS_FILE, () -> transcriptsIn(folder), name -> Cloud.read(folder.resolve(name)),
            theirs -> theirs.forEach((name, text) -> {
                if (TRANSCRIPT.matcher(name).matches() && !Files.exists(folder.resolve(name))) Cloud.write(folder.resolve(name), text);
            }));
    }

    /** One round of the vault's own parts, over the vault ({@code plain}: the account itself, for its computers). */
    void sync(Storage sealed, Storage plain, Instant now) throws IOException {
        for (AccountPart p : parts) p.sync(sealed, now);
        transcripts.sync(sealed);
        computers.sync(sealed, plain, now);
        sessions.roundDone();
    }

    /**
     * Without a hold on the vault here (turned off, gone, forgotten here, disconnected), the sessions this computer kept
     * of it go too. Never throws: a file that won't go is tried again next time.
     */
    void unlessHeld() {
        if (Settings.get().getString(ID) == null) forgetSessions();
    }

    /**
     * This computer found removed from the vault ({@link CloudSync.VaultState#REMOVED}): the sessions it kept of it go, while
     * the vault's id stays (a way in may let it back). Never throws.
     */
    void removedHere() {
        forgetSessions();
    }

    private void forgetSessions() {
        try {
            sessions.forget();
        } catch (RuntimeException e) {
            System.err.println("Cloud: the sessions kept here: " + e.getClass().getSimpleName()); // never what they hold
        }
    }

    /** Each computer's file, as the last open round read them. */
    Computers computers() { return computers; }

    void unseen() {
        parts.forEach(AccountPart::unseen);
        transcripts.unseen();
        computers.unseen();
    }

    /** Whether the file at {@code path} holding {@code plain} is one of these parts as this computer sent or agreed on it. */
    boolean sentHere(String path, byte[] plain) {
        return parts.stream().anyMatch(p -> p.holds(path, plain)) || transcripts.holds(path, plain) || computers.holds(path, plain);
    }

    /** The transcripts' names here, each one of ours. */
    private static Set<String> transcriptsIn(Path dir) {
        if (!Files.isDirectory(dir)) return Set.of();
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(PathParts::name).filter(n -> TRANSCRIPT.matcher(n).matches()).collect(Collectors.toSet());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * This round's hold on the vault: its state, and the vault's key while {@link CloudSync.VaultState#OPEN}, in memory only
     * until {@link #close} clears it.
     */
    static final class Round implements AutoCloseable {
        private final CloudSync.VaultState state;
        /** Both null unless {@link CloudSync.VaultState#OPEN}. */
        private final byte @Nullable [] vk;
        private final Vault.@Nullable Info vault;
        // The vault's parts that didn't open this round (their logical paths), and those of them that went up anew
        // from here.
        private final Set<String> damaged = new java.util.concurrent.CopyOnWriteArraySet<>();
        private final Set<String> replaced = new java.util.concurrent.CopyOnWriteArraySet<>();

        private Round(CloudSync.VaultState state, byte @Nullable [] vk) {
            this(state, vk, null);
        }

        private Round(CloudSync.VaultState state, byte @Nullable [] vk, Vault.@Nullable Info vault) {
            this.state = state;
            this.vk = vk;
            this.vault = vault;
        }

        CloudSync.VaultState state() { return state; }

        boolean open() { return state == CloudSync.VaultState.OPEN; }

        /** A copy of the vault's key while open, for its holder to clear. */
        byte[] key() {
            if (vk == null) throw new IllegalStateException("The vault isn't open");
            return vk.clone();
        }

        /** Where the texts go this round, for {@link TextSync#run(Storage, String)}: this vault, or the plain account. */
        String textsTo() { return open() ? "vault:" + info().id() : TextSync.PLAIN; }

        /** The vault open this round: asked only while {@link #open}. */
        Vault.Info info() { return Objects.requireNonNull(vault, "the vault isn't open"); }

        /** Where the personal parts go this round: the account itself without a vault, the vault when open, nowhere otherwise. */
        @Nullable Storage personal(Storage plain) {
            return switch (state) {
                case NONE -> plain;
                case OPEN -> new SealedStorage(plain, Objects.requireNonNull(vk)::clone, path -> replaceable(plain, path),
                    path -> { if (damaged.contains(path)) replaced.add(path); });
                case LOCKED, DECLINED, REMOVED, UNRECOGNIZED, MISSING -> null;
            };
        }

        /**
         * A part of the vault that doesn't open (a removed computer's, sealed with the old key, or damaged) is taken for
         * none, so this computer's own copy goes up in its place, only while the vault is still at this round's generation:
         * one sealed with a newer key than this round's is never written over with this one. Texts never: each has one
         * writer, which isn't this computer for another's.
         */
        private boolean replaceable(Storage plain, String path) {
            if (!path.startsWith(CloudAccount.SETTINGS_DIR + "/") || !Vault.at(plain, info())) return false;
            damaged.add(path);
            return true;
        }

        /** The parts that went up anew this round in place of one that didn't open (their file names). */
        List<String> replaced() { return names(replaced); }

        /** The parts that didn't open this round and still don't: nothing of this computer's went up in their place. */
        List<String> damaged() {
            Set<String> left = new java.util.TreeSet<>(damaged);
            left.removeAll(replaced);
            return names(left);
        }

        private static List<String> names(Set<String> paths) {
            return paths.stream().map(p -> p.substring(p.lastIndexOf('/') + 1)).sorted().toList();
        }

        @Override
        public void close() {
            if (vk != null) Arrays.fill(vk, (byte) 0);
        }

        @Override
        public String toString() {
            return "VaultParts.Round[" + state + "]";
        }
    }

    /** A vault there and not this computer's to open: locked, or declined if this computer chose to go on without it. */
    private static Round closed(Settings s) {
        return new Round(s.getBool(DECLINED, false) ? CloudSync.VaultState.DECLINED : CloudSync.VaultState.LOCKED, null);
    }

    /**
     * The vault's state here, read from the account: none there (and one this computer held is gone, so its hold here is
     * forgotten); there but not this computer's to open (a vault file that doesn't read, another vault, no key here, or
     * declined); this computer's slot gone or not opening with its key (removed: nothing is sent, nothing deleted); or open.
     * {@code sentHere} says which files this computer sent itself, by logical path and content: after the key changed, only
     * those are sealed again with the new key, and then {@code keyTaken} runs (what this computer always sends anew).
     */
    static Round open(Storage plain, BiPredicate<String, byte[]> sentHere, Runnable keyTaken) throws IOException {
        return open(plain, sentHere, keyTaken, true);
    }

    /** The same; {@code mayJoin} false once this computer just joined: read once more, never joined again in this call. */
    private static Round open(Storage plain, BiPredicate<String, byte[]> sentHere, Runnable keyTaken, boolean mayJoin) throws IOException {
        Settings s = Settings.get();
        byte[] file = plain.get(Vault.INFO);
        Vault.Info info = Vault.parse(file);
        String held = s.getString(ID);
        // A vault file that doesn't read (damaged, half written, another's) is no sign of no vault: nothing goes up plain,
        // and a key held here isn't forgotten over it.
        if (info == null && file != null) return closed(s);
        if (info == null) {
            // Its file deleted is no sign it was turned off: only the mark that opens with this computer's key is, and a
            // computer that saw the vault without holding it has no key to believe a mark with.
            if (held != null ? !VaultOff.says(plain, held) : s.getString(SEEN) != null) return new Round(CloudSync.VaultState.MISSING, null);
            if (held != null || s.getBool(DECLINED, false)) gone();
            return new Round(CloudSync.VaultState.NONE, null);
        }
        seen(info);
        if (!info.id().equals(held)) VaultMove.forget(); // another vault than the one moved into: it's moved into afresh
        String key = s.getString(KEY);
        if (key == null || !info.id().equals(held)) {
            return mayJoin && joined(plain, info, s) ? open(plain, sentHere, keyTaken, false) : closed(s);
        }
        VaultSlot slot = Vault.slot(plain, info, Cloud.machine());
        if (slot == null || slot.method() != VaultSlot.Method.COMPUTER) return new Round(CloudSync.VaultState.REMOVED, null);
        byte[] slotKey;
        try {
            slotKey = Base64.getDecoder().decode(key);
        } catch (IllegalArgumentException e) {
            return new Round(CloudSync.VaultState.REMOVED, null);
        }
        try {
            if (info.generation() > slot.generation()) return taken(plain, info, slot, slotKey, s, sentHere, keyTaken);
            byte[] vk = slot.unwrap(slotKey);
            ownKeyBack(plain, info, slot, slotKey, vk, s);
            accountBack(plain, info, vk);
            VaultOff.remember(info, vk);
            return new Round(CloudSync.VaultState.OPEN, vk, info);
        } catch (VaultCrypto.Broken e) {
            return new Round(CloudSync.VaultState.REMOVED, null);
        } finally {
            Arrays.fill(slotKey, (byte) 0);
        }
    }

    /**
     * A vault this computer holds no key for, opened with the account's own way in (being connected is enough): this
     * computer gets its slot in {@code info} and holds it, as with any way in. Not on a computer that holds another vault
     * (it never leaves one by itself: the page offers the account's way in), declined it or forgot it here, nor under the
     * vault's old names (a way in opened there is a writing job's, {@link CloudRenames}). A write that fails leaves it
     * locked, and the round goes on (the next one tries again). Whether it joined.
     */
    private static boolean joined(Storage plain, Vault.Info info, Settings s) {
        String held = s.getString(ID);
        boolean declined = s.getBool(DECLINED, false);
        boolean forgotten = info.id().equals(s.getString(FORGOTTEN));
        if (!accountOpens || held != null || declined || forgotten || plain instanceof OldVault) return false;
        byte[] vk = null;
        try {
            vk = Vault.openWithAccount(plain, info);
            if (vk == null) return false;
            VaultActions.join(plain, info, vk);
            return true;
        } catch (IOException e) {
            return false;
        } finally {
            if (vk != null) Arrays.fill(vk, (byte) 0);
        }
    }

    /**
     * The account's own way in written where the vault has none at its generation (one made before there was one). Best
     * effort: the next round tries again.
     */
    private static void accountBack(Storage plain, Vault.Info info, byte[] vk) {
        String at = info.id() + ":" + info.generation();
        if (!accountOpens || at.equals(accountThere) || plain instanceof OldVault) return;
        try {
            if (Vault.ensureAccount(plain, info, vk)) accountThere = at;
        } catch (IOException e) {
            // Written next round.
        }
    }

    /**
     * The vault gone from the account (turned off here or elsewhere): this computer's hold on it forgotten, and going on
     * without it too, so a vault made later is asked about afresh.
     */
    static void gone() {
        forget();
        Settings.get().set(DECLINED, null);
        Settings.get().set(SEEN, null);
        Settings.get().set(FORGOTTEN, null);
    }

    /** {@code vault} found in the account (or made here): kept as the one seen, in place of any other. */
    static void seen(Vault.Info vault) {
        Settings s = Settings.get();
        if (!vault.id().equals(s.getString(SEEN))) s.set(SEEN, vault.id());
    }

    /**
     * This computer's hold on the vault forgotten here: the vault itself and the other computers left as they are, and
     * that it saw one ({@link #SEEN}) kept.
     */
    static void forget() {
        Settings s = Settings.get();
        for (String k : new String[] {ID, KEY, PRIVATE, VaultActions.UNCONFIRMED, VaultOff.KEY, VaultMove.RECORD}) s.set(k, null);
        VaultMove.forget();
        VaultPeers.forget();
        // Telegram's two-step password is kept for the vault alone: it doesn't stay on a computer that let go of it.
        app.unichat.settings.KeptSecrets.forget(app.unichat.settings.KeptSecrets.Kind.PASSWORD);
    }

    /**
     * This computer's slot showing another public key than its own (put in by someone holding the vault key, to be offered
     * the next one): its own put back. Best effort: the next round tries again.
     */
    private static void ownKeyBack(Storage plain, Vault.Info info, VaultSlot slot, byte[] slotKey, byte[] vk, Settings s) {
        byte[] own = ownPublicKey(s);
        if (own == null || Arrays.equals(own, VaultNext.publicKey(slot, vk))) return;
        try {
            Vault.rewrap(plain, info, slot, slotKey, vk, own);
        } catch (IOException e) {
            // Put back next round.
        }
    }

    /** This computer's slot written again under {@code label}, with the same key: only its name in the vault changes. */
    static void relabel(Storage plain, Vault.Info info, byte[] vk, String label) throws IOException {
        Settings s = Settings.get();
        VaultSlot own = Vault.slot(plain, info, Cloud.machine());
        String key = s.getString(KEY);
        if (own == null || own.method() != VaultSlot.Method.COMPUTER || key == null) {
            throw new IOException(I18n.t("cloud.error.vaultNotOpen"));
        }
        byte[] slotKey;
        try {
            slotKey = Base64.getDecoder().decode(key);
        } catch (IllegalArgumentException e) {
            throw new IOException(I18n.t("cloud.error.vaultNotOpen"), e);
        }
        try {
            Vault.rewrap(plain, info, own, slotKey, vk, ownPublicKey(s), label);
        } finally {
            Arrays.fill(slotKey, (byte) 0);
        }
    }

    /** The public half of {@link #PRIVATE}; null when there's none here or it isn't one. */
    private static byte @Nullable [] ownPublicKey(Settings s) {
        byte[] privateKey = privateKey(s);
        if (privateKey == null) return null;
        try {
            return VaultNext.publicOf(privateKey);
        } finally {
            Arrays.fill(privateKey, (byte) 0);
        }
    }

    /** {@link #PRIVATE} as kept here, for its holder to clear; null when there's none or it isn't base64. */
    private static byte @Nullable [] privateKey(Settings s) {
        String saved = s.getString(PRIVATE);
        try {
            return saved == null ? null : Base64.getDecoder().decode(saved);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The vault's key changed since this computer's slot was written: the new one offered to it, opened with its private
     * key and vouched for with the key it holds; what it sent with the old one meanwhile sealed again (its slot still
     * opens the old key); its slot then taken to the new key. Until that last write, the next round does it all again.
     * No offer it can take: removed, when another computer's offer says the change is real; otherwise a change nobody it
     * knows made (a generation raised through the account), where it keeps its key and sends nothing.
     */
    private static Round taken(Storage plain, Vault.Info info, VaultSlot slot, byte[] slotKey, Settings s,
                               BiPredicate<String, byte[]> sentHere, Runnable keyTaken) throws IOException {
        byte[] old;
        try {
            old = slot.unwrap(slotKey);
        } catch (VaultCrypto.Broken e) {
            return new Round(CloudSync.VaultState.REMOVED, null);
        }
        byte[] vk = null;
        try {
            vk = offered(slot, info, s, old);
            if (vk == null) {
                return new Round(Vault.vouched(plain, info, old) ? CloudSync.VaultState.REMOVED : CloudSync.VaultState.UNRECOGNIZED, null);
            }
            // What can't be read is left: a stray entry never holds this computer on the old key.
            VaultReseal.run(plain, old, vk, sentHere);
            keyTaken.run();
            Vault.rewrap(plain, info, slot, slotKey, vk, ownPublicKey(s));
            VaultOff.remember(info, vk);
            return new Round(CloudSync.VaultState.OPEN, vk, info);
        } catch (IOException | RuntimeException e) {
            if (vk != null) Arrays.fill(vk, (byte) 0);
            throw e;
        } finally {
            Arrays.fill(old, (byte) 0);
        }
    }

    /** The key offered in this computer's slot, vouched for with {@code held}; null when there's none it can take. */
    private static byte @Nullable [] offered(VaultSlot slot, Vault.Info info, Settings s, byte[] held) {
        byte[] privateKey = privateKey(s);
        if (privateKey == null) return null;
        try {
            return VaultNext.take(slot, privateKey, info.generation(), held);
        } catch (VaultCrypto.Broken e) {
            return null;
        } finally {
            Arrays.fill(privateKey, (byte) 0);
        }
    }
}
