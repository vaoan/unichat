package app.unichat.cloud;

import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;

import app.unichat.api.VaultView;

import app.unichat.api.Computer;

import app.unichat.Present;
import app.unichat.settings.Settings;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;

import static java.nio.charset.StandardCharsets.UTF_8;

/**
 * For screens' tests: this computer connected to an account in memory ({@link FakeDav}), with its {@link Cloud} as the
 * app makes it, and what another computer of the person's does there (makes the vault, adds itself). Everything it set
 * on this computer is put back on {@link #close}.
 */
public final class VaultFixture implements AutoCloseable {
    public static final String HERE = "1b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44";
    public static final String OTHER = "3d8c5b5a-2f3e-4e2a-9c73-8b4f9e3a4d66";
    private static final List<String> ACCOUNT = List.of("cloud.service", "cloud.url", "cloud.user", "cloud.secret", "cloud.settingsBase");

    private final FakeDav dav;
    private final Map<String, String> were = new HashMap<>();
    private final Map<String, String> portableWere;
    private final Cloud cloud;
    private final Path photos;
    private final Path data;
    /** Each bridge's logins on this computer, as its server would read them ({@link #sessionsHere}). */
    private volatile Map<String, List<SharedSession>> sessionsHere = Map.of();
    private final List<List<SharedSession>> sessionsArrived = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Each round's hashes of this computer's own values, as handed with the vault's sessions. */
    private final List<Map<String, String>> ownArrived = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<java.util.concurrent.CountDownLatch> held = new java.util.concurrent.CopyOnWriteArrayList<>();
    private byte @Nullable [] vk;
    /** What this computer says is signed in here, as the app's accounts would ({@link #signedHere}). */
    private volatile List<Computer.Signed> signedHere = List.of();
    /** Each chats' preferences file taken from the account, and each pinned messages' file, in order. */
    private final List<String> preferencesAdopted = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> pinsAdopted = new java.util.concurrent.CopyOnWriteArrayList<>();

    @SuppressWarnings("StaticAssignmentInConstructor") // the vault seam is the whole test's, put back by close()
    public VaultFixture(Path dir) throws IOException {
        dav = new FakeDav("u", "p");
        portableWere = Settings.get().portable();
        were.putAll(VaultComputer.kept());
        for (String k : ACCOUNT) were.put(k, Settings.get().getString(k));
        for (String k : VaultComputer.KEYS) Settings.get().set(k, null);
        Settings.get().set("cloud.machine", HERE);
        VaultParts.accountOpens = false; // NOPMD: AssignmentToNonFinalStatic, the seam is the whole test's, put back by close(); a vault the account alone doesn't open unless a test says so
        Settings.get().set("cloud.media", "false");
        new CloudAccount(CloudService.OTHER, dav.url(), "u", "p").save();
        data = Files.createDirectories(dir.resolve("here"));
        photos = data.resolve("Fotos");
        cloud = Cloud.create(data, () -> null, b -> preferencesAdopted.add(new String(b, UTF_8)), () -> { },
            () -> Files.isDirectory(photos) ? List.of(photos) : List.of(),
            new CloudInputs.Texts(data.resolve("texts"), p -> false, s -> { }),
            new CloudInputs.Personal(() -> "{}".getBytes(UTF_8), b -> pinsAdopted.add(new String(b, UTF_8)), data.resolve("transcripts"), () -> signedHere,
                () -> sessionsHere, (live, own) -> {
                    sessionsArrived.add(live);
                    ownArrived.add(own);
                }));
    }

    public Cloud cloud() {
        return cloud;
    }

    private Storage storage() {
        return new WebDav(dav.url(), "u", "p");
    }

    /** This computer as a fresh Unichat finds it: no account connected yet (the account still answers at {@link #url}). */
    public void notConnected() {
        CloudAccount.forget();
    }

    /** The account's address, to connect to it as a person would. */
    public String url() {
        return dav.url();
    }

    /**
     * What another computer of the person's sent: its settings with its chats' preferences, its pinned messages (only
     * with a vault: they never travel plain) and one kept text; sealed when the vault is made ({@link #otherComputerMadeIt}).
     */
    public void otherSent(Map<String, String> settings, String preferences, @Nullable String pins, String textFile, String text) throws IOException {
        java.time.Instant at = java.time.Instant.parse("2026-12-01T09:00:00Z");
        Storage to = vk == null ? storage() : sealed();
        to.mkdirs(CloudAccount.SETTINGS_DIR);
        to.put(CloudAccount.SETTINGS_FILE, Bundle.of(OTHER, at, settings, Bundle.readPreferences(preferences.getBytes(UTF_8))).toBytes());
        if (pins != null) to.put(VaultParts.PINNED_FILE, Bundle.of(OTHER, at, Map.of("pinned-messages.json", pins), null).toBytes());
        String folder = TextSync.ROOT + "/" + OTHER;
        to.mkdirs(folder);
        to.put(folder + "/" + textFile, text.getBytes(UTF_8));
        to.put(folder + "/" + TextIndex.NAME, TextIndex.write(Map.of(textFile, (long) text.getBytes(UTF_8).length)));
    }

    /** Each chats' preferences file this computer took from the account, in order. */
    public List<String> preferencesAdopted() {
        return List.copyOf(preferencesAdopted);
    }

    /** Each pinned messages' file this computer took from the vault, in order. */
    public List<String> pinsAdopted() {
        return List.copyOf(pinsAdopted);
    }

    /** Another computer made the vault (and gave it {@code password}, unless null); its recovery code as printed. */
    public String otherComputerMadeIt(@Nullable String password) throws IOException, Vault.Exists {
        Vault.Created made = Vault.create(storage(), OTHER, "Escritorio");
        vk = made.vk();
        if (password != null) Vault.addPassword(storage(), vk, password.toCharArray());
        return Vault.newRecovery(storage(), vk).shown();
    }

    /** The account's own way in taken out of the vault, as vaults were made before there was one. */
    public void removeAccountWayIn() throws IOException {
        for (VaultSlot slot : Vault.slots(storage())) {
            if (slot.method() == VaultSlot.Method.ACCOUNT) Vault.removeSlot(storage(), slot.id());
        }
    }

    /** Whether being connected to the account opens the vault here by itself, as it does outside the tests of a locked vault. */
    public VaultFixture accountOpens(boolean opens) {
        VaultParts.accountOpens = opens;
        return this;
    }

    /** One more computer of the vault's, under {@code label} (needs the vault made by {@link #otherComputerMadeIt}). */
    public void anotherComputer(String machine, String label) throws IOException {
        Vault.addComputer(storage(), Present.of(vk), machine, label);
    }

    /** What is signed in on this computer from now on, as its next round says. */
    public void signedHere(List<Computer.Signed> signed) {
        signedHere = List.copyOf(signed);
    }

    /** Each bridge's logins on this computer from now on (a bridge left out couldn't be read), as its next round reads them. */
    public void sessionsHere(Map<String, List<SharedSession>> sessions) {
        sessionsHere = Map.copyOf(sessions);
    }

    /** Each round's hashes of this computer's own values (by account key), handed with the vault's sessions, in order. */
    public List<Map<String, String>> ownArrived() {
        return List.copyOf(ownArrived);
    }

    /** Each list of the vault's live sessions handed on so far, in order. */
    public List<List<SharedSession>> sessionsArrived() {
        return List.copyOf(sessionsArrived);
    }

    /** This computer's data folder. */
    public Path data() {
        return data;
    }

    /** {@code machine}'s sessions part, sealed in the vault, as that computer writes it. */
    public void sessionsFrom(String machine, List<SharedSession> sessions) throws IOException {
        Storage sealed = sealed();
        sealed.mkdirs(CloudAccount.SETTINGS_DIR);
        sealed.put(CloudSync.Part.SESSIONS.path(), SessionsPart.bundle(machine, java.time.Instant.parse("2026-12-01T09:00:00Z"), sessions).toBytes());
    }

    /** The vault's sessions part as it is now, by key; empty when there's none. */
    public Map<String, SharedSession> vaultSessions() throws IOException {
        Bundle b = Bundle.parse(sealed().get(CloudSync.Part.SESSIONS.path()));
        return b == null ? Map.of() : SessionsPart.entries(b);
    }

    /** This computer opens the vault with its recovery {@code code}, as the page does. */
    public void openHere(String code) throws InterruptedException, ExecutionException {
        cloud.vault().openVault(VaultView.Way.RECOVERY, code.toCharArray()).get();
    }

    /** {@code machine}'s file of what's signed in on it, sealed in the vault, as that computer writes it. */
    public void computerFile(String machine, String name, List<Computer.Signed> signed) throws IOException {
        Storage sealed = sealed();
        sealed.mkdirs(Computers.DIR);
        sealed.put(Computers.DIR + "/" + machine + ".json", Computers.json(new Computer(machine, name, java.time.Instant.parse("2026-12-01T09:00:00Z"), signed)));
    }

    /** {@code machine}'s file under the vault's computers, damaged (it opens with no key). */
    public void damageComputerFile(String machine) {
        dav.files.put(Vault.ROOT + "/Computers/" + machine + ".json", "dañado".getBytes(UTF_8));
    }

    /** A part of the vault ({@code unichat-pinned.json}…) damaged in the account: it no longer opens. */
    public void damagePart(String file) {
        dav.files.put(Vault.ROOT + "/Settings/" + file, "dañado".getBytes(UTF_8));
    }

    /** {@code machine}'s way into the vault taken away (another computer removed it). */
    public void removeComputer(String machine) throws IOException {
        Vault.removeComputer(storage(), Present.of(Vault.info(storage())), machine);
    }

    /** The account's vault as the sync classes see it, sealed with the key another computer holds. */
    Storage sealed() {
        byte[] key = Present.of(vk);
        return new SealedStorage(storage(), key::clone);
    }

    /** The account itself. */
    Storage plain() {
        return storage();
    }

    /** Every request the account was asked so far ("PUT path", "GET path"…), in order. */
    public List<String> requests() {
        return List.copyOf(dav.log);
    }

    /** How many times {@code machine}'s slot was written. */
    public long slotWrites(String machine) {
        return dav.log.stream().filter(("PUT " + Vault.SLOTS + "/" + machine + ".json")::equals).count();
    }

    /** This computer's way in deleted by another computer: removed from the vault. */
    public void removeHere() throws IOException {
        Vault.removeComputer(storage(), Present.of(Vault.info(storage())), HERE);
    }

    /** {@code vault.json}'s generation raised by someone with only the account: nothing vouches for it. */
    public void raiseGenerationByHand() throws IOException {
        Vault.Info info = Present.of(Vault.info(storage()));
        dav.put(Vault.INFO, ("{\"id\":\"" + info.id() + "\",\"created\":\"" + info.created() + "\",\"generation\":"
            + (info.generation() + 1) + "}").getBytes(UTF_8));
    }

    /** {@code vault.json} deleted by someone with only the account, the vault not turned off. */
    public void deleteVaultFileByHand() {
        dav.files.remove(Vault.INFO);
    }

    /** Whether {@code machine}'s slot holds an offer of the vault's current key (it takes it on its next round). */
    public boolean offeredTheKey(String machine) throws IOException {
        Vault.Info info = Present.of(Vault.info(storage()));
        VaultSlot slot = Vault.slot(storage(), info, machine);
        return slot != null && slot.params().has(VaultNext.NEXT);
    }

    /** The vault's computers in the account (machine → label). */
    public Map<String, String> computers() throws IOException {
        return Vault.computers(storage());
    }

    /** The ways in the account's vault has, by method name. */
    public Set<String> ways() throws IOException {
        Set<String> out = new java.util.TreeSet<>();
        for (VaultSlot s : Vault.slots(storage())) if (s.method() != VaultSlot.Method.COMPUTER) out.add(s.method().name());
        return out;
    }

    /** The account's next PUT of {@code path} fails (the network dropped), once. */
    public void failOnce(String path) {
        dav.failOnce.add(path);
    }

    /** The account's next DELETE of the vault's folder fails, once (its file can still go). */
    public void failVaultDeleteOnce() {
        dav.failDeleteOnce.add(Vault.ROOT);
    }

    /** The account's next PUT of {@code path} waits until the returned step runs (also on {@link #close}). */
    public Runnable holdOnce(String path) {
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        dav.holdOnce.put(path, latch);
        return latch::countDown;
    }

    /** The account's next read of the vault's {@code vault.json} (each look at the vault's state) waits until the returned step runs. */
    public Runnable holdVaultReadOnce() {
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);
        dav.holdReadOnce.put(Vault.INFO, latch);
        return latch::countDown;
    }

    /** Media turned on here, with {@code n} photos to go up, in order ({@code p0.jpg}, {@code p1.jpg}…). */
    public void photos(int n) throws IOException {
        Files.createDirectories(photos);
        for (int i = 0; i < n; i++) Files.writeString(photos.resolve("p" + i + ".jpg"), "foto " + i);
        Settings.get().set("cloud.media", "true");
    }

    /** A request held: {@link #arrived} waits until it's there, {@link #release} lets it go (also on {@link #close}). */
    public record Held(java.util.concurrent.CountDownLatch at, java.util.concurrent.CountDownLatch go) {
        public void arrived() throws InterruptedException {
            at.await();
        }

        public void release() {
            go.countDown();
        }
    }

    /** The account's next upload of photo {@code i} (of {@link #photos}) held. */
    public Held holdPhoto(int i) {
        Held h = new Held(new java.util.concurrent.CountDownLatch(1), new java.util.concurrent.CountDownLatch(1));
        held.add(h.go());
        String path = CloudAccount.MEDIA + "/Fotos/p" + i + ".jpg";
        dav.arrived.put(path, h.at());
        dav.holdOnce.put(path, h.go());
        return h;
    }

    /** How many times the account was asked for the vault's {@code vault.json} (each look at the vault's state). */
    public long vaultReads() {
        return dav.log.stream().filter(("GET " + Vault.INFO)::equals).count();
    }

    /** Once every vault job asked so far is done (the page's reloads included). */
    public void vaultJobsDone() throws InterruptedException, ExecutionException {
        cloud.vaultJobsOver().get();
    }

    /** Whether the account still holds a vault (anything under its folder). */
    public boolean vaultThere() {
        return dav.files.keySet().stream().anyMatch(p -> p.startsWith(Vault.ROOT + "/"));
    }

    /** Every file in the account, as it is now. */
    public Map<String, byte[]> files() {
        Map<String, byte[]> out = new HashMap<>();
        dav.files.forEach((p, b) -> out.put(p, b.clone()));
        return out;
    }

    /** Whether the account holds the same files as {@code before}, byte for byte. */
    public boolean same(Map<String, byte[]> before) {
        return before.keySet().equals(dav.files.keySet()) && before.entrySet().stream().allMatch(e -> Arrays.equals(e.getValue(), dav.files.get(e.getKey())));
    }

    @Override
    public void close() throws ExecutionException, InterruptedIOException {
        VaultParts.accountOpens = true;
        dav.holdOnce.values().forEach(java.util.concurrent.CountDownLatch::countDown); // nothing waits past the test
        dav.holdReadOnce.values().forEach(java.util.concurrent.CountDownLatch::countDown);
        held.forEach(java.util.concurrent.CountDownLatch::countDown); // a held upload let go, also once it's under way
        try { // NOPMD: UseTryWithResources, the fixture's own close
            cloud.stop();
            cloud.vaultJobsOver().get(); // what a step asked for runs before the account goes
            cloud.syncNow().get();
        } catch (InterruptedException e) {
            // Not thrown as it is: try-with-resources would lose the interrupt when it's suppressed (javac's "try" lint).
            Thread.currentThread().interrupt();
            throw (InterruptedIOException) new InterruptedIOException("closing the vault fixture").initCause(e);
        } finally {
            // Put back even when the wait above is cut short (a test's time ran out): the settings outlive the run.
            dav.close();
            if (vk != null) Arrays.fill(vk, (byte) 0);
            Settings.get().replacePortable(portableWere, k -> false);
            were.forEach(Settings.get()::set);
        }
    }
}
