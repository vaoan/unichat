package app.unichat.cloud;

import app.unichat.api.CloudService;
import app.unichat.api.CloudSync;

import app.unichat.settings.Settings;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * One computer of the person's, for tests of rounds over a {@link FakeDav}: its own folder, its own settings (swapped in
 * and out of the one {@link Settings} around each call), its own {@link Cloud}.
 */
final class VaultComputer {
    /** What each computer holds of the settings. */
    static final List<String> KEYS = List.of(CloudNames.DONE, CloudNames.KEPT, VaultNames.LEFT, "cloud.machine", VaultActions.NAME, VaultParts.ID, VaultParts.KEY, VaultParts.PRIVATE, VaultParts.DECLINED,
        "cloud.base.settings", "cloud.base.ai", "cloud.base.secrets", "cloud.base.pinned", "cloud.media", "cloud.settings", "cloud.lastVerify",
        "server.telegram.apiId", "server.telegram.apiHash", "gif.giphy.key", "cloud.dropboxAppKey", "cloud.pcloudClientId", "stt.command",
        "ui.theme", "ui.accent", VaultPeers.KEY, VaultActions.UNCONFIRMED, VaultMove.MOVED_AT, VaultMove.QUIET_SINCE, VaultMove.STRAYS_SEEN, VaultOff.KEY, VaultMove.RECORD, VaultParts.SEEN, VaultParts.FORGOTTEN, VaultMove.KNOWN,
        SessionsPart.HERE, SessionsPart.BURIED, SessionsPart.BASE,
        "olderChats.telegram.extra", "olderChats.discord.extra", "olderChats.linkedin.all", "olderChats.instagram.once",
        "app.update.dismissed", "app.update.latest", "cache.mediaMb", "cache.stickerMb", "cache.stickerCount", "ai.engine");

    final Map<String, @Nullable String> values = new HashMap<>();
    final Path data;
    private final FakeDav account;
    private final Path dir;
    private final String machine;
    final Cloud cloud;
    final AtomicInteger pinnedAdopted = new AtomicInteger();
    /** Each bridge's logins here, as {@code LocalServer.sharedSessions} would give them. */
    volatile Map<String, List<app.unichat.support.SharedSession>> sessions = Map.of();
    /** What the vault's sessions part handed on, each time. */
    final List<List<app.unichat.support.SharedSession>> arrived = new java.util.concurrent.CopyOnWriteArrayList<>();
    /** Whether the account is still connected here: false, as disconnecting in Ajustes leaves it (no account). */
    volatile boolean connected = true;

    /** Its chats' preferences, as the app's service keeps them; null: none (the settings carry no preferences). */
    final app.unichat.service.@Nullable PreferencesFile prefs;

    VaultComputer(FakeDav account, Path dir, String machine) throws IOException {
        this(account, dir, machine, false);
    }

    /** What else it keeps, merged with the parts as the app's are ({@link CloudInputs.Kept}). */
    private final CloudInputs.Kept kept;

    VaultComputer(FakeDav account, Path dir, String machine, boolean withPreferences) throws IOException {
        this(account, dir, machine, withPreferences, CloudInputs.Kept.NONE);
    }

    /**
     * @param withPreferences whether it keeps its chats' preferences, sent and taken in with the settings
     * @param kept what else it keeps (drafts, the library…)
     */
    VaultComputer(FakeDav account, Path dir, String machine, boolean withPreferences, CloudInputs.Kept kept) throws IOException {
        this(account, dir, machine, withPreferences, kept, null);
    }

    /**
     * A computer on an older Unichat, as far as its chats' preferences go: its file is these bytes, sent and taken in as
     * they are, nothing of today's reading applied to them ({@link #olderFile}).
     */
    static VaultComputer older(FakeDav account, Path dir, String machine, String preferences) throws IOException {
        return new VaultComputer(account, dir, machine, false, CloudInputs.Kept.NONE,
                new java.util.concurrent.atomic.AtomicReference<>(preferences.getBytes(StandardCharsets.UTF_8)));
    }

    /** The older Unichat's file ({@link #older}); null for every other computer. */
    final java.util.concurrent.atomic.@Nullable AtomicReference<byte[]> olderFile;

    private VaultComputer(FakeDav account, Path dir, String machine, boolean withPreferences, CloudInputs.Kept kept,
                          java.util.concurrent.atomic.@Nullable AtomicReference<byte[]> older) throws IOException {
        this.kept = kept;
        this.olderFile = older;
        values.put("cloud.machine", machine);
        this.account = account;
        this.dir = dir;
        this.machine = machine;
        data = Files.createDirectories(dir.resolve(machine));
        Path photos = Files.createDirectories(data.resolve("Ana"));
        Files.writeString(photos.resolve("a.jpg"), "foto");
        CloudAccount a = new CloudAccount(CloudService.OTHER, account.url(), "u", "p");
        app.unichat.service.PreferencesFile chats = withPreferences
            ? new app.unichat.service.PreferencesFile(data.resolve("preferences.json"), data.resolve("server-seen.json")) : null;
        prefs = chats;
        in(); // its machine id, which the texts are made with
        java.util.function.Supplier<byte[]> json = older != null ? older::get : () -> chats == null ? null : chats.json();
        java.util.function.Predicate<byte[]> replace = b -> {
            if (older != null) older.set(b);
            return chats == null || chats.replace(b);
        };
        cloud = Cloud.create(() -> connected ? a : null, data, json, replace, () -> { },
            () -> List.of(photos),
            new CloudInputs.Texts(data.resolve("texts"), p -> false, s -> { }),
            new CloudInputs.Personal(this::pins, theirs -> {
                pinnedAdopted.incrementAndGet();
                try {
                    Files.write(data.resolve("pinned-messages.json"), theirs);
                } catch (IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }, data.resolve("transcripts"), List::of, () -> sessions, (live, own) -> arrived.add(live)), kept);
        out();
    }

    /** Unichat started again on this computer: a new cloud over the same folder, with the settings it had. */
    VaultComputer restarted() throws IOException {
        if (prefs != null) prefs.flush();
        VaultComputer again = new VaultComputer(account, dir, machine, prefs != null, kept);
        again.values.putAll(values);
        return again;
    }

    /** The settings {@link #KEYS} as they are, to put back after the test. */
    static Map<String, String> kept() {
        Map<String, String> out = new HashMap<>();
        for (String k : KEYS) out.put(k, Settings.get().getString(k));
        return out;
    }

    /** As {@code PinnedMessages.json} gives them: what the file holds, here. */
    private byte[] pins() {
        try {
            Path p = data.resolve("pinned-messages.json");
            return Files.exists(p) ? Files.readAllBytes(p) : "{}".getBytes(StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private void in() {
        for (String k : KEYS) Settings.get().set(k, values.get(k));
    }

    private void out() {
        for (String k : KEYS) values.put(k, Settings.get().getString(k));
    }

    VaultComputer set(String key, @Nullable String value) {
        values.put(key, value);
        return this;
    }

    @Nullable String get(String key) {
        return values.get(key);
    }

    VaultComputer write(String file, String text) throws IOException {
        Path p = data.resolve(file);
        Files.createDirectories(PathParts.parent(p));
        Files.writeString(p, text);
        return this;
    }

    @Nullable String read(String file) throws IOException {
        Path p = data.resolve(file);
        return Files.exists(p) ? Files.readString(p) : null;
    }

    /** What starts the work {@link #as} waits for; throwing nothing checked, it adds nothing to what {@code as} throws. */
    @FunctionalInterface
    interface Call<T, E extends Exception> {
        T call() throws E;
    }

    /** What {@code call} gives, run as this computer: its settings in while it runs. */
    <T extends @Nullable Object, E extends Exception> T as(Call<Future<T>, E> call) throws E, InterruptedException, java.util.concurrent.ExecutionException {
        in();
        try {
            return call.call().get();
        } finally {
            out();
        }
    }

    /** What {@code call} gives, run now as this computer (a call that blocks until it's done: the handoffs). */
    <T extends @Nullable Object, E extends Exception> T now(Call<T, E> call) throws E {
        in();
        try {
            return call.call();
        } finally {
            out();
        }
    }

    CloudSync.Status round() throws InterruptedException, java.util.concurrent.ExecutionException {
        return as(cloud::syncNow);
    }

    /**
     * The vault's state a round read from the account. A round that failed (the network, the fake's server) says the
     * state last read, not what the account holds now: that fails here with the round's own error, never later as a
     * stale state taken for the answer (VaultOutTest, 2026-12-25: a vault "not replaced" that was a request never answered).
     */
    CloudSync.VaultState vault() throws InterruptedException, java.util.concurrent.ExecutionException {
        CloudSync.Status s = round();
        org.junit.jupiter.api.Assertions.assertNull(s.error(), "the round failed, so its vault state is the one read before");
        return s.vault();
    }

    void textsNow() throws InterruptedException, java.util.concurrent.ExecutionException {
        as(cloud::textsNow);
    }

    /** The vault {@code made} here, as {@code VaultActions.create} leaves this computer: opened, and the one to record who sent plain. */
    VaultComputer madeHere(Vault.Created made) {
        return opened(made.info(), made.computer()).set(VaultMove.RECORD, made.info().id());
    }

    /** Opened here: this computer's key and the vault's id kept, as opening it with a way in leaves them. */
    VaultComputer opened(Vault.Info vault, Vault.Computer computer) {
        set(VaultParts.ID, vault.id());
        set(VaultParts.KEY, Base64.getEncoder().encodeToString(computer.key()));
        return set(VaultParts.PRIVATE, Base64.getEncoder().encodeToString(computer.pair().getPrivate().getEncoded()));
    }
}
