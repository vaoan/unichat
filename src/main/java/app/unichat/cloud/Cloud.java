package app.unichat.cloud;

import app.unichat.api.Computer;

import app.unichat.api.CloudSync;

import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.SafeFile;
import app.unichat.support.Seen;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The person's own storage account, kept up to date while Unichat runs: the settings and what the AI learned stay the
 * same on every computer connected to it (applied at once, no restart), and what chats save goes up. One round now and
 * then, and one right after something is saved; one at a time, on a thread of its own. Without an account, nothing.
 */
public final class Cloud implements CloudSync {
    /** How often everything uploaded is checked against the account (also on "Verificar ahora"). */
    static final Duration VERIFY_EVERY = Duration.ofDays(1);

    private static final String STYLE_FILE = StyleText.FILE;

    /** The account connected now; null when none is. */
    private final Supplier<@Nullable CloudAccount> account;
    /** The settings, what the AI learned, the media library: each merged per entry ({@link EntriesPart}). */
    private final List<AccountPart> parts;
    private final MediaUpload media;
    private final MediaTurn mediaTurn;
    private final TextSync texts;
    private final VaultParts vaultParts;
    private final CloudVault vaultJobs = new CloudVault(this);
    private final Handoffs handoffs = new Handoffs(this, java.time.InstantSource.system());
    private final CloudRenames renames;
    /** The vault's state last read: when it changes, what was seen of the account is another storage's. */
    private @Nullable VaultState lastVault;
    private final Object vaultLock = new Object();
    /**
     * Held by a round's vault part (everything but media) and by every vault job: a job never runs alongside what reads or
     * writes the vault and the personal parts, and never waits for media (hours: a day's check, a long video). Always
     * taken before {@link #keyLock}, {@link #vaultLock} and {@code TextSync}'s own.
     */
    private final java.util.concurrent.locks.ReentrantLock vaultPart = new java.util.concurrent.locks.ReentrantLock();
    /** How many vault jobs ran, under {@link #vaultPart}: one since a round's vault part means its state is read again. */
    private long vaultJobsDone;
    /** The texts alone never run while the vault's key changes or is forgotten here: they'd go with a key just replaced. */
    private final java.util.concurrent.locks.ReentrantLock keyLock = new java.util.concurrent.locks.ReentrantLock();
    private final java.util.function.Consumer<java.util.Set<String>> textsArrived;
    /** Asking for the texts alone, apart from the round: a round may be busy sending a video for minutes. */
    private final ExecutorService textsWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cloud-texts");
        t.setDaemon(true);
        return t;
    });
    /** The texts' turn asked and not started yet: more asks meanwhile join it. */
    private @Nullable CompletableFuture<Void> textsPending;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cloud");
        t.setDaemon(true);
        return t;
    });
    /** Ajustes → Nube → Bóveda's jobs, one at a time, apart from the round's thread: they never queue behind its media. */
    private final ExecutorService vaultWorker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "cloud-vault");
        t.setDaemon(true);
        return t;
    });
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /**
     * A round asked by the timer or by being seen again and not started yet: either asking meanwhile joins it, so a long
     * round has at most one behind it.
     */
    private final java.util.concurrent.atomic.AtomicBoolean roundQueued = new java.util.concurrent.atomic.AtomicBoolean();
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeListener takes away what addListener added
    private final java.util.function.Consumer<Boolean> onSeen = seen -> {
        if (seen) queueRound("the round on being seen");
    };
    private @Nullable ScheduledExecutorService timer;
    /** A round and a vault job both tell it: what changes a part of it does so in one step ({@code updateAndGet}). */
    private final java.util.concurrent.atomic.AtomicReference<Status> status = new java.util.concurrent.atomic.AtomicReference<>(Status.OFF);
    /** Tests: runs once, after a vault job read the status to tell its state and before it's told (a round may publish meanwhile). */
    volatile @Nullable Runnable beforeTold;
    private int uploaded;
    private Moving moving = Moving.NONE;

    /** @param parts the settings first (synced by scope), what the AI learned second, then the rest */
    Cloud(Supplier<@Nullable CloudAccount> account, List<AccountPart> parts, MediaUpload media, TextSync texts,
          java.util.function.Consumer<java.util.Set<String>> textsArrived, VaultParts vaultParts) {
        this.texts = texts;
        this.vaultParts = vaultParts;
        this.renames = new CloudRenames(texts, keyLock, this::unseen, this::openVault);
        this.textsArrived = textsArrived;
        this.account = account;
        this.parts = List.copyOf(parts);
        this.media = media;
        this.mediaTurn = new MediaTurn(media, Seen.get()::now);
    }

    /**
     * The cloud for the account this computer saved, if any.
     *
     * @param preferences each chat's options and the folders, as {@code preferences.json} holds them
     * @param adoptPreferences takes the account's in their place, at once
     * @param settingsAdopted after the account's settings were taken: whatever shows them applies them
     * @param mediaFolders where chats save
     * @param texts what chats say
     * @param personal what only the vault carries
     * @param kept what else the person keeps, merged with the parts it travels in
     */
    public static Cloud create(Path dataDir, Supplier<byte[]> preferences, Predicate<byte[]> adoptPreferences,
                               Runnable settingsAdopted, Supplier<List<Path>> mediaFolders, CloudInputs.Texts texts, CloudInputs.Personal personal,
                               CloudInputs.Kept kept) {
        return create(CloudAccount::saved, dataDir, preferences, adoptPreferences, settingsAdopted, mediaFolders, texts, personal, kept);
    }

    /** The same with the account given (tests: one that isn't this computer's saved one). */
    static Cloud create(Supplier<@Nullable CloudAccount> account, Path dataDir, Supplier<byte[]> preferences, Predicate<byte[]> adoptPreferences,
                        Runnable settingsAdopted, Supplier<List<Path>> mediaFolders, CloudInputs.Texts texts, CloudInputs.Personal personal,
                        CloudInputs.Kept kept) {
        java.util.function.Function<Instant, Bundle> settingsHere =
                now -> Bundle.of(machine(), now, Settings.get().portable(), Bundle.readPreferences(preferences.get()));
        List<EntryFamily> withSettings = new java.util.ArrayList<>(List.of(SettingsEntries.family(settingsAdopted),
                PreferenceEntries.family(preferences, adoptPreferences)));
        withSettings.addAll(kept.settings());
        EntriesPart settings = new EntriesPart(CloudAccount.SETTINGS_FILE, "settings", dataDir, withSettings, new EntriesPart.Before(settingsHere,
                old -> {
                    Map<String, com.fasterxml.jackson.databind.JsonNode> entries = new java.util.TreeMap<>(SettingsEntries.of(old.settings()));
                    entries.putAll(PreferenceEntries.tagged(old.preferences()));
                    return entries;
                }, live -> Bundle.of(machine(), Instant.EPOCH, SettingsEntries.settings(live), PreferenceEntries.whole(live))));
        Path style = dataDir.resolve(STYLE_FILE);
        List<EntryFamily> withStyle = new java.util.ArrayList<>(List.of(StyleText.family(style)));
        withStyle.addAll(kept.ai());
        List<AccountPart> parts = new java.util.ArrayList<>(List.of(settings, new EntriesPart(Part.AI.path(), "ai", dataDir, withStyle,
                new EntriesPart.Before(now -> Bundle.of(machine(), now, Map.of(STYLE_FILE, read(style)), null), StyleText::of,
                        live -> Bundle.of(machine(), Instant.EPOCH, StyleText.whole(live), null)))));
        EntryFamily library = kept.library();
        if (library != null) { // new: no Unichat of before has it
            parts.add(new EntriesPart(Part.LIBRARY.path(), "library", dataDir, List.of(library), new EntriesPart.Before(
                now -> Bundle.of(machine(), now, Map.of(), null), old -> Map.of(), live -> Bundle.of(machine(), Instant.EPOCH, Map.of(), null))));
        }
        CloudInputs.Copies copies = kept.copies();
        if (copies != null) parts.add(new CopiesPart(copies)); // after the library's: its favourites are the merged ones
        return new Cloud(account, parts,
                new MediaUpload(dataDir.resolve("cloud-uploaded.txt"), mediaFolders, texts.made()),
                new TextSync(texts.dir(), dataDir.resolve("cloud-texts.json"), machine()), texts.arrived(),
                new VaultParts(personal, dataDir, kept.written()));
    }

    /** This computer, as the account's files say who wrote them. */
    static String machine() {
        String id = Settings.get().getString("cloud.machine");
        if (id == null) {
            id = UUID.randomUUID().toString();
            Settings.get().set("cloud.machine", id);
        }
        return id;
    }

    @Override
    public Status status() {
        Status s = status.get();
        if (s.connected() || s.lastSync() != null || s.error() != null || account.get() == null) return s;
        // An account and no round over yet (its first took 8 minutes on the person's PC): connected, being checked.
        return new Status(true, null, null, s.uploaded(), s.waiting(), s.now(), s.retrying(), s.nextRetry(), s.conflicts(),
                s.lastVerified(), vaultKnown(s.vault()), s.moving(), s.vaultNotice(), s.mediaPaused());
    }

    /** Set once a round of this session has the account's settings and choices in, or found no account. */
    private volatile boolean settingsHeard;

    /**
     * Whether this computer's settings and choices are as the account has them: a round of this session got past them
     * (or there's no account). Before, a choice made on another computer may not be here yet.
     */
    public boolean settingsHeard() { return settingsHeard; }

    /** The vault's state as the last round found it. */
    private VaultState vaultState() { return status().vault(); }

    /** Runs on the cloud's thread after each round. */
    @Override
    public void addListener(Runnable r) { listeners.add(r); }

    @Override
    public void removeListener(Runnable r) { listeners.remove(r); }

    /**
     * A round every {@code every} from now; a round also right after anything is saved ({@link #syncNow}), and one when
     * Unichat is seen again, for the media that waited; the timer's and that one share {@link #queueRound}.
     */
    public synchronized void start(Duration every) {
        if (timer != null) return;
        Seen.get().addListener(onSeen);
        timer = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "cloud-timer");
            t.setDaemon(true);
            return t;
        });
        var _ = timer.scheduleWithFixedDelay(this::tick, 0, every.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** The timer's round, joining one already queued (tests call it directly). */
    void tick() {
        queueRound("the timer's round");
    }

    public synchronized void stop() {
        Seen.get().removeListener(onSeen);
        if (timer != null) timer.shutdownNow();
        timer = null;
    }

    /**
     * The timer's round, or seen again (for the media that waited): one round on the cloud's thread. Seen calls it under
     * its lock, so it takes none: a flag says one is queued and not started, and more asks meanwhile join it (at most one
     * behind a running round). {@code what} names it in the log.
     */
    private void queueRound(String what) {
        if (!roundQueued.compareAndSet(false, true)) return;
        worker.execute(() -> {
            roundQueued.set(false);
            try {
                round();
            } catch (RuntimeException e) {
                System.err.println("Cloud: " + what + ": " + Errors.message(e)); // the next round tries again
            }
        });
    }

    /** One round with the account; its result once done. */
    @Override
    public CompletableFuture<Status> syncNow() {
        return CompletableFuture.supplyAsync(this::round, worker);
    }

    /**
     * Without a vault, today's round: the settings and what the AI learned by their switch, the texts by media's. With it
     * open here, all of that and the vault's own parts, sealed, whatever media's switch says. Locked, declined or removed
     * here: nothing personal. Media by its own switch in all of them.
     */
    private Status round() {
        CloudAccount a = account.get();
        if (a == null) {
            settingsHeard = true;
            return publish(Status.OFF);
        }
        Storage dav = a.storage();
        Instant now = Instant.now();
        VaultPass pass;
        try {
            pass = vaultPass(dav, now);
        } catch (IOException | RuntimeException e) {
            return publish(finished(status().lastSync(), Errors.message(e), status().vault(), null, mediaTurn.waitsNow(now)));
        }
        settingsHeard = true; // what the account holds of the settings is in (or this computer doesn't take them)
        String mediaFailed = null;
        boolean check = renames.mayCheck(); // nothing left under media's old name that the check would send again
        try {
            mediaTurn.run(dav, now, progressOf(Step.UPLOADING), progressOf(Step.VERIFYING), check);
        } catch (IOException | RuntimeException e) {
            mediaFailed = Errors.message(e);
        }
        uploaded += mediaTurn.sent(); // a check that failed doesn't take back what went up before it
        if (mediaFailed != null) {
            return publish(finished(status().lastSync(), mediaFailed, vaultAfter(dav, pass), null, mediaTurn.waited()));
        }
        VaultState vault = vaultAfter(dav, pass);
        return publish(finished(now, pass.textsFailed(), vault, vault == pass.state() ? pass.notice() : null, mediaTurn.waited()));
    }

    /** What a round's vault part found: the state, why the texts or the move failed (or null), and what the vault left. */
    private record VaultPass(VaultState state, @Nullable String textsFailed, @Nullable Notice notice, long jobsSeen) {}

    /**
     * Everything of a round but media: the vault's state, the personal parts, the texts and the move in, under
     * {@link #vaultPart}, so no vault job runs alongside; its hold on the vault (the key) cleared before media starts.
     */
    private VaultPass vaultPass(Storage dav, Instant now) throws IOException {
        vaultPart.lock();
        try {
            String renameFailed = renames.plain(dav); // before anything reads a folder of the account
            Storage at = VaultNames.at(dav); // the vault under its old names until it's moved
            try (VaultParts.Round vault = stateOf(at)) {
                if (vault.open() && (at != dav || VaultNames.left(dav))) {
                    @Nullable String[] why = {null};
                    at = renames.vault(dav, at, vault, failed -> why[0] = failed);
                    if (renameFailed == null) renameFailed = why[0];
                    if (at == null) return new VaultPass(vault.state(), renameFailed, null, vaultJobsDone); // with another key now
                }
                if (vault.open()) seePeers(at, vault);
                Storage personal = vault.personal(at);
                boolean all = vault.open() || CloudAccount.settings(); // the vault is its own switch
                if (personal != null && (vault.open() || !renames.settingsWait())) {
                    if (all) {
                        doing(new Activity(Step.SETTINGS, 0, 0, null));
                        parts.get(0).sync(personal, now);
                        doing(new Activity(Step.LEARNED, 0, 0, null));
                        for (AccountPart p : parts.subList(1, parts.size())) p.sync(personal, now);
                    }
                    if (vault.open()) vaultParts.sync(personal, at, now);
                }
                String textsFailed = renameFailed;
                Storage textsTo = textsTo(vault, personal);
                if (textsTo != null) {
                    try {
                        syncTexts(textsTo, vault.textsTo()); // small and what a deleted message is read from: before a long video
                    } catch (IOException e) {
                        if (textsFailed == null) textsFailed = Errors.message(e); // told, but the media still go up
                    }
                }
                if (vault.open()) {
                    String moveFailed = moveIn(at, java.util.Objects.requireNonNull(personal), vault.info().id(), now); // open: the vault
                    if (textsFailed == null) textsFailed = moveFailed;
                }
                return new VaultPass(vault.state(), textsFailed, notice(at, vault), vaultJobsDone);
            }
        } finally {
            vaultPart.unlock();
        }
    }

    /**
     * The vault's state to tell once media is over: the vault part's, unless a vault job ran meanwhile (made, opened,
     * turned off…), when it's read again, so a round never tells the state from before the job; that failing, the one
     * last read.
     */
    private VaultState vaultAfter(Storage dav, VaultPass pass) {
        vaultPart.lock();
        try (VaultParts.Round vault = vaultJobsDone == pass.jobsSeen() ? null : stateOf(VaultNames.at(dav))) {
            return vault == null ? pass.state() : vault.state();
        } catch (IOException | RuntimeException e) {
            System.err.println("Cloud: the vault after media: " + Errors.message(e)); // read again next round
            return vaultKnown(pass.state());
        } finally {
            vaultPart.unlock();
        }
    }

    /**
     * The vault's state now, for a round or the texts alone: when it isn't the one last read, every part forgets the
     * stamps it saw, since a plain file and its sealed copy may carry the same.
     */
    VaultParts.Round stateOf(Storage dav) throws IOException {
        VaultParts.Round vault = openVault(dav); // asked outside the lock: the other thread never waits on the network for it
        try {
            synchronized (vaultLock) {
                if (vault.state() != lastVault) {
                    lastVault = vault.state();
                    unseen();
                }
            }
            if (vault.state() == VaultState.REMOVED) vaultParts.removedHere(); // a computer left out keeps no one's logins
            return vault;
        } catch (IOException | RuntimeException e) {
            vault.close();
            throw e;
        }
    }

    /** Every part reads the account's file afresh: it's another one now, whatever its stamp. */
    private void unseen() throws IOException {
        parts.forEach(AccountPart::unseen);
        vaultParts.unseen();
        texts.unseen();
    }

    /** The other computers' keys pinned as first seen here ({@link VaultPeers}), for the next change of key; best effort. */
    private static void seePeers(Storage dav, VaultParts.Round vault) {
        byte[] vk = vault.key();
        try {
            VaultPeers.see(dav, vault.info(), vk);
        } catch (IOException | RuntimeException e) {
            System.err.println("Cloud: the vault's computers: " + Errors.message(e)); // seen next round
        } finally {
            Arrays.fill(vk, (byte) 0);
        }
    }

    /** What the vault left or replaced this round; null when nothing. */
    private @Nullable Notice notice(Storage dav, VaultParts.Round vault) {
        java.util.Set<String> damagedTexts = vault.open() ? this.texts.damaged() : java.util.Set.of();
        Map<String, String> named = new java.util.TreeMap<>();
        if (!damagedTexts.isEmpty()) {
            Map<String, String> labels;
            try {
                labels = Vault.computers(dav);
            } catch (IOException e) {
                labels = Map.of(); // named by machine alone this round
            }
            for (String machine : damagedTexts) named.put(machine, labels.getOrDefault(machine, ""));
        }
        Notice n = new Notice(parts(vault.replaced()), parts(vault.damaged()), named,
            vault.open() ? vaultParts.computers().damaged() : Map.of());
        return n.none() ? null : n;
    }

    private static List<Part> parts(List<String> files) {
        return files.stream().map(Part::of).filter(java.util.Objects::nonNull).toList();
    }

    /** The vault's state here ({@link VaultParts#open}), knowing what this computer sent and that its texts' index goes anew. */
    VaultParts.Round openVault(Storage dav) throws IOException {
        return VaultParts.open(dav, this::sentHere, () -> {
            try {
                texts.indexAgain();
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    /** Whether a file of the vault is one this computer sent itself: its own texts as it has them, or a part as it agreed on it. */
    private boolean sentHere(String path, byte[] plain) {
        try {
            return texts.sentHere(path, plain) || parts.stream().anyMatch(p -> p.holds(path, plain)) || vaultParts.sentHere(path, plain);
        } catch (IOException e) {
            return false;
        }
    }

    /** The texts go sealed while the vault is open here, plain by media's switch without one, and nowhere otherwise. */
    private static @Nullable Storage textsTo(VaultParts.Round vault, @Nullable Storage personal) {
        return personal != null && (vault.open() || CloudAccount.media()) ? personal : null;
    }

    /**
     * What's still plain goes into the vault, after the vault's own parts and texts went (so they're never copied over),
     * and who still sends plain is named; why it couldn't, or null.
     */
    private @Nullable String moveIn(Storage dav, Storage sealed, String vaultId, Instant now) {
        try {
            VaultMove.Result r;
            synchronized (texts) { // TextSync.run's own lock: never alongside textsNow, which writes this computer's texts
                r = VaultMove.run(dav, sealed, vaultId, now);
            }
            Map<String, String> strays = r.strays().isEmpty() ? Map.of() : VaultMove.names(dav, r.strays());
            moving = new Moving(moving.files() + r.moved().size(), r.moved().isEmpty() ? moving.at() : now, strays, r.planted());
            return r.error();
        } catch (IOException e) {
            return Errors.message(e);
        }
    }

    private void syncTexts(Storage dav, String to) throws IOException {
        java.util.Set<String> came = texts.run(dav, to);
        if (!came.isEmpty()) textsArrived.accept(came);
    }

    /**
     * The texts alone, now, on a thread of their own (a round may be sending a video): what this computer kept goes up,
     * what the others kept comes. Done at once without an account; a failure is the next round's to tell.
     */
    @Override
    public synchronized CompletableFuture<Void> textsNow() {
        if (textsPending != null) return textsPending;
        CompletableFuture<Void> f = new CompletableFuture<>();
        textsPending = f; // NOPMD: UnusedAssignment, the next caller reads it while the worker runs
        textsWorker.execute(() -> {
            synchronized (this) {
                textsPending = null;
            }
            try {
                CloudAccount a = account.get();
                if (a != null) {
                    keyLock.lock(); // the vault's names read under it: a move of them holds it from start to end
                    try {
                        Storage dav = VaultNames.at(a.storage());
                        try (VaultParts.Round vault = stateOf(dav)) {
                            Storage to = textsTo(vault, vault.personal(dav));
                            if (to != null) syncTexts(to, vault.textsTo());
                        }
                    } finally {
                        keyLock.unlock();
                    }
                }
            } catch (IOException | RuntimeException e) {
                System.err.println("Cloud: texts: " + Errors.message(e));
            }
            f.complete(null);
        });
        return f;
    }

    /** The other computers of the vault as the last round read their files; none unless the vault is open here. */
    @Override
    public List<Computer> computers() {
        return vaultState() == VaultState.OPEN ? vaultParts.computers().others() : List.of();
    }

    /** Where the person's computers ask each other in (Telegram), each call a vault job of its own ({@link Handoffs}). */
    public app.unichat.support.HandoffBox handoffs() { return handoffs; }

    /** What Ajustes → Nube → Bóveda does with the vault, each job on the vault's thread ({@link CloudVault}). */
    @Override
    public CloudVault vault() { return vaultJobs; }

    @FunctionalInterface
    interface Job<T extends @Nullable Object> {
        T run(Storage dav) throws IOException;
    }

    /** {@code job}, which only reads the vault or changes nothing of its files and keys, as {@link #onWorker(Job, boolean)} says. */
    <T extends @Nullable Object> CompletableFuture<T> onWorker(Job<T> job) {
        return onWorker(job, false);
    }

    /**
     * {@code job} on the vault's thread, never alongside a round's vault part nor the texts alone, and never waiting for a
     * round's media; a failure completes the future with it. One that {@code writes} the vault's keys or files (a change of
     * key, a turn-off, a way in added or opened) never writes its old names while another computer switches them: the
     * vault is moved first where it's open here, or after where the job opened it ({@link CloudRenames#forJob}); any other
     * sees the vault where it is, and never runs the move (the page opening reads it).
     */
    <T extends @Nullable Object> CompletableFuture<T> onWorker(Job<T> job, boolean writes) {
        return onWorker(job, writes, null);
    }

    /**
     * {@link #onWorker(Job, boolean)}, given up with {@link app.unichat.support.HandoffBox.Busy} when its turn hasn't come
     * {@code wait} after it was asked (null: as long as it takes), counting the time behind other jobs: it never runs after
     * that. Timed out by its caller and run later anyway, every ask of the Telegram hand-over piled up behind a long
     * round, one listing after another, and each next one timed out behind them (logged again and again).
     */
    <T extends @Nullable Object> CompletableFuture<T> onWorker(Job<T> job, boolean writes, @Nullable Duration wait) {
        long by = wait == null ? 0 : System.nanoTime() + wait.toNanos();
        return CompletableFuture.supplyAsync(() -> {
            try {
                if (wait == null) vaultPart.lock();
                else {
                    long left = by - System.nanoTime(); // its time behind other jobs counts: late, it doesn't run
                    if (left <= 0 || !vaultPart.tryLock(left, TimeUnit.NANOSECONDS)) {
                        throw new app.unichat.support.HandoffBox.Busy();
                    }
                }
                try {
                    CloudAccount a = account.get(); // once it's this job's turn: disconnected meanwhile is no account
                    if (a == null) throw new NoAccount();
                    keyLock.lock();
                    try {
                        Storage dav = a.storage();
                        Storage at = writes ? renames.forJob(dav) : VaultNames.at(dav);
                        T done = job.run(at);
                        if (writes) renames.afterJob(dav, at);
                        return done;
                    } finally {
                        keyLock.unlock();
                    }
                } finally {
                    vaultJobsDone++;
                    vaultPart.unlock();
                    vaultParts.unlessHeld(); // turned off, forgotten or left here: nothing of it stays (it never throws)
                    toldAsRead();
                }
            } catch (IOException e) { // NOPMD: ExceptionAsFlowControl, one failure path for no account and a failed job
                throw new java.util.concurrent.CompletionException(e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                java.io.InterruptedIOException stopped = new java.io.InterruptedIOException("Interrupted");
                stopped.initCause(e);
                throw new java.util.concurrent.CompletionException(stopped);
            }
        }, vaultWorker);
    }

    /** No account connected once a vault job's turn came. */
    static final class NoAccount extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        NoAccount() {
            super(I18n.t("cloud.error.vaultNotOpen"));
        }
    }

    /** Whether something waits for the key's lock (tests: the texts alone held behind a round's move of the vault). */
    boolean keyWaiting() {
        return keyLock.hasQueuedThreads();
    }

    /** Whether a vault job waits for a round's vault part to end (tests: the job is asked and held, not yet run). */
    boolean vaultJobWaiting() {
        return vaultPart.hasQueuedThreads();
    }

    /** Done once every vault job asked before it is (tests: nothing of theirs runs after the account goes). */
    CompletableFuture<Void> vaultJobsOver() {
        return CompletableFuture.runAsync(() -> { }, vaultWorker);
    }

    private Status finished(@Nullable Instant lastSync, @Nullable String error, VaultState vault, @Nullable Notice vaultNotice,
                            boolean mediaPaused) {
        int waiting;
        try {
            waiting = media.waiting();
        } catch (IOException ignored) {
            waiting = status().waiting();
        }
        String verified = Settings.get().getString(MediaTurn.LAST_VERIFY);
        return new Status(true, lastSync, error, uploaded, waiting, null, media.retrying(), media.nextRetry(), media.conflicts(),
                verified == null ? null : Instant.parse(verified), vault, moving, vaultNotice, mediaPaused);
    }

    /** Checks everything uploaded against the account now, repairing what differs, then the usual round. */
    @Override
    public CompletableFuture<Status> verifyNow() {
        mediaTurn.verifyAsked();
        return syncNow();
    }

    /**
     * Files as they're handled, with their bytes as they go out and the round's speed (bytes since the round's first
     * byte over the time since): told at most a few times a second.
     */
    private MediaUpload.Progress progressOf(Step step) {
        long[] round = {0, 0, 0}; // bytes of finished files, the file in progress, when the first byte went (ns)
        long[] told = {0};
        Activity[] at = {null};
        return new MediaUpload.Progress() {
            @Override public void uploading(int done, int total, String name) {
                round[0] += round[1];
                round[1] = 0;
                at[0] = new Activity(step, done, total, name);
                doing(at[0]);
            }

            @Override public void sent(long bytes, long size) {
                long now = System.nanoTime();
                if (round[2] == 0) round[2] = now;
                round[1] = bytes;
                if (now - told[0] < 250_000_000L && bytes < size) return;
                told[0] = now;
                double secs = Math.max(0.001, (now - round[2]) / 1e9);
                Activity a = at[0];
                if (a != null) doing(new Activity(a.step(), a.done(), a.total(), a.item(), bytes, size, (long) ((round[0] + bytes) / secs)));
            }
        };
    }

    /**
     * Mid-round: the status as it was, saying what it's doing now and the vault's state last read (a job may have read
     * another since the round's vault part: the page reloads on a state it doesn't show).
     */
    private void doing(Activity a) {
        status.updateAndGet(s -> s.doing(a).vault(vaultKnown(s.vault())));
        told();
    }

    /** The vault's state last read here, by a round, the texts or a job; {@code otherwise} before any. */
    private VaultState vaultKnown(VaultState otherwise) {
        synchronized (vaultLock) {
            return lastVault == null ? otherwise : lastVault;
        }
    }

    /**
     * After a vault job: the state it read told at once, when the status says another (a round may be in its media for
     * hours). In one step: a round telling its end meanwhile is changed in turn, never written over with its middle.
     */
    private void toldAsRead() {
        Status[] was = {null};
        Status now = status.updateAndGet(s -> {
            was[0] = s;
            Status next = s.vault(vaultKnown(s.vault()));
            Runnable hook = beforeTold;
            beforeTold = null;
            if (hook != null) hook.run();
            return next;
        });
        if (now != was[0]) told();
    }

    /**
     * A round's end told (the listeners told each time, even of the same); without a hold on the vault now (disconnected,
     * or found turned off this round) nothing of it stays here.
     */
    private Status publish(Status s) {
        vaultParts.unlessHeld();
        status.set(s);
        told();
        return s;
    }

    private void told() {
        for (Runnable r : listeners) r.run();
    }

    /** Whether {@code a} answers with this login: the account to keep (pCloud's with its email, to show who), or why not. */
    public static CompletableFuture<CloudAccount> verify(CloudAccount a) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return verified(a, a.storage());
            } catch (IOException e) {
                throw new java.util.concurrent.CompletionException(e);
            }
        });
    }

    /** {@code a} as {@code s} answers for it, in one request: with who it is when the service says so. */
    static CloudAccount verified(CloudAccount a, Storage s) throws IOException {
        String email = s.who();
        return email == null ? a : new CloudAccount(a.service(), a.url(), email, a.secret());
    }

    TextSync texts() { return texts; }

    static String read(Path file) {
        try {
            return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    static void write(Path file, String text) {
        try {
            SafeFile.at(file, ".cloud").write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
