package app.unichat.settings;

import app.unichat.api.Preferences;
import app.unichat.support.BackgroundWriter;
import app.unichat.support.Folders;
import app.unichat.support.SafeFile;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

/**
 * User preferences ({@code settings.properties}, which travels with the person) and session and per-machine state
 * ({@code session.properties}, see {@link #staysOnThisMachine}), in the per-OS app data folder:
 * Windows {@code %APPDATA%\Unichat}, macOS {@code ~/Library/Application Support/Unichat},
 * Linux {@code $XDG_CONFIG_HOME/unichat}.
 * A change never waits for the disk: it's written on a thread of its own, once for many changes in a row
 * ({@link #flush} waits for it, and quitting must call it).
 */
public final class Settings implements Preferences {

    /**
     * The lasting "Load older chats" limits ({@code bridge.ChatLimits}: how many more chats Telegram and Discord bring,
     * LinkedIn all): what the person asked of every bridge of theirs, so they travel; each bridge reads them at its start.
     * Before {@link #INSTANCE}: its constructor reads it ({@link #migrate}).
     */
    static final java.util.Set<String> LASTING_OLDER_CHATS = java.util.Set.of(app.unichat.bridge.ChatLimits.TELEGRAM_EXTRA,
            app.unichat.bridge.ChatLimits.DISCORD_EXTRA, app.unichat.bridge.ChatLimits.LINKEDIN_ALL);

    private static final Settings INSTANCE = new Settings(dataDir());

    private final Path dir;
    private final Path file;
    private final Path sessionFile;
    /** Preferences, safe to copy between machines. */
    private final Properties props = new Properties();
    /** Session, secrets and per-machine state (see {@link #staysOnThisMachine}); never copied. */
    private final Properties machine = new Properties();
    /** set() runs on the UI thread, and every reader needs this lock: the files are written and synced off both. */
    private final java.util.concurrent.atomic.AtomicBoolean folderKept = new java.util.concurrent.atomic.AtomicBoolean();
    private final BackgroundWriter writer = new BackgroundWriter("settings-save", this, this::writeOnce);

    @SuppressFBWarnings(value = "SING_SINGLETON_HAS_NONPRIVATE_CONSTRUCTOR", justification = "package-private for the tests, which each make their own over a folder")
    Settings(Path dir) {
        this.dir = dir;
        this.file = dir.resolve("settings.properties");
        this.sessionFile = dir.resolve("session.properties");
        load(file, props);
        load(sessionFile, machine);
        migrate();
    }

    /** True for keys that hold the session, a secret or a value only meaningful on this computer. */
    static boolean staysOnThisMachine(String key) {
        return key.startsWith("matrix.") || key.startsWith("session.") || key.startsWith("server.")
                || key.startsWith("window.") || key.startsWith("discord.guilds.")
                // What the update check heard, about the version installed here; a version dismissed goes only sealed
                // in the vault (app.CloudKept): in the plain settings, anyone holding the account could hide a release.
                || key.startsWith("app.update.")
                // The caches' budgets, for this computer's disk; the AI program, as installed here.
                || key.startsWith("cache.") || key.equals("ai.engine")
                // Folders where chats' things are saved, and the AI's folder: paths of this computer.
                || key.startsWith("autosave.") || key.equals("ai.folder")
                // A command this computer runs, and the engine that says to run it: from the cloud, anyone able to
                // write there would choose what runs here.
                || key.equals("stt.command") || key.equals("stt.engine")
                // The cloud account: its login, and what this computer last agreed on with it.
                || key.startsWith("cloud.")
                // Whether this computer's Telegram bridge already re-synced its chats: a marker, not a choice.
                || key.equals("telegram.chatSyncLimit")
                // "Load older chats": each step's markers and the one-shot limits are about this computer's bridges.
                || (key.startsWith("olderChats.") && !LASTING_OLDER_CHATS.contains(key))
                // Whether the favourites were rebuilt from their sets once: a marker, not a choice.
                || key.equals("library.favoritesRebuilt")
                || (key.startsWith("gif.") && key.endsWith(".key"))
                // A kept PIN or password (KeptSecrets): a secret, it travels only sealed in the vault.
                || KeptSecrets.keptHere(key);
    }

    private Properties holder(String key) { return staysOnThisMachine(key) ? machine : props; }

    /**
     * Moves machine keys left in settings.properties (older versions, or a crash between the two writes) to
     * session.properties, and keys that travel now out of it. The session file is written first, so a crash never loses
     * the session; on a conflict the file a key belongs in wins.
     */
    private void migrate() {
        var moving = props.stringPropertyNames().stream().filter(Settings::staysOnThisMachine).toList();
        for (String k : moving) {
            machine.putIfAbsent(k, props.getProperty(k));
            props.remove(k);
        }
        // A key kept apart before that travels now (a lasting limit): to the portable file. Only those named, never by
        // elimination: a key a mistake stopped keeping apart is never published by this move.
        var travelling = machine.stringPropertyNames().stream().filter(LASTING_OLDER_CHATS::contains).toList();
        for (String k : travelling) {
            props.putIfAbsent(k, machine.getProperty(k));
            machine.remove(k);
        }
        if (!moving.isEmpty() || !travelling.isEmpty()) save();
        try {
            Files.deleteIfExists(dir.resolve("settings.properties.docker-backup"));
        } catch (IOException e) {
            System.err.println("Could not delete the old settings backup: " + e);
        }
    }

    public static Settings get() { return INSTANCE; } // lgtm[java/unsynchronized-getter] the one instance, a final field: not the getter of set(key, value)

    public static Path dataDir() { return app.unichat.support.DataDir.of(); }

    @Override
    public Path dir() { return dir; }

    /**
     * Files there that couldn't be read (on Windows an antivirus or OneDrive holds one for a moment): taken as empty,
     * the next save would write that emptiness over the session and every setting.
     */
    private final java.util.Set<Path> unread = new java.util.HashSet<>();

    private void load(Path from, Properties into) {
        if (!Files.exists(from)) return;
        try (InputStream in = Files.newInputStream(from)) {
            into.load(in);
        } catch (IOException e) {
            unread.add(from);
            System.err.println("Could not read settings: " + e);
        }
    }

    /**
     * Whether {@code target} may be written: yes unless it couldn't be read; then it is read again, and what it holds
     * joins what changed meanwhile (which wins). Still unreadable: left alone.
     */
    private boolean readable(Path target, Properties into) {
        if (!unread.contains(target)) return true;
        Properties there = new Properties();
        try (InputStream in = Files.newInputStream(target)) {
            there.load(in);
        } catch (IOException e) {
            System.err.println("Settings not saved, " + target.getFileName() + " still can't be read: " + e);
            return false;
        }
        there.forEach(into::putIfAbsent);
        unread.remove(target);
        return true;
    }

    /** Saves on the writer's thread; see {@link #writeOnce}. */
    private void save() { writer.request(); }

    /**
     * Returns once every change so far is on disk, or failed to be (logged as ever): for quitting and for tests that read
     * the files. Blocks, so never on the UI thread during normal use.
     */
    @Override
    public void flush() { writer.flush(); }

    /**
     * A copy under the lock, the disk outside it: session.properties first, then settings.properties; each through a
     * temp file, so a failure keeps the old one.
     */
    private void writeOnce() {
        Properties session = null;
        Properties portable = null;
        synchronized (this) {
            if ((!machine.isEmpty() || Files.exists(sessionFile)) && readable(sessionFile, machine)) session = copy(machine);
            if (readable(file, props)) portable = copy(props);
        }
        try {
            // The session, the vault's keys, the core's link: other accounts can't enter it. Once a run: not at every save.
            if (folderKept.compareAndSet(false, true)) Folders.ownerOnlyIfItCan(dir);
            if (session != null) write(sessionFile, session, "Unichat session and secrets: do not copy to another computer", true);
            if (portable != null) write(file, portable, "Unichat settings", false);
        } catch (IOException e) {
            System.err.println("Could not save settings: " + e);
        }
    }

    private static Properties copy(Properties from) {
        Properties copy = new Properties();
        copy.putAll(from);
        return copy;
    }

    private void write(Path target, Properties from, String comment, boolean ownerOnly) throws IOException {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        from.store(content, comment);
        SafeFile.replace(target, content.toByteArray(), ownerOnly);
    }

    /** The settings that may travel to another computer (none of this one's: those are apart). */
    public synchronized java.util.Map<String, String> portable() {
        java.util.Map<String, String> copy = new java.util.TreeMap<>();
        for (String k : props.stringPropertyNames()) copy.put(k, props.getProperty(k));
        return copy;
    }

    /**
     * The keys that are the person's, not a computer's, which the vault carries: never anything run here, a path of this
     * computer, a session or the way to the vault. Plus each GIF service's key ({@link #vaultSecret}).
     */
    public static final java.util.Set<String> VAULT_SECRETS = java.util.Set.of(TelegramKeyFormat.ID, TelegramKeyFormat.HASH,
            "cloud.dropboxAppKey", "cloud.pcloudClientId");
    private static final java.util.regex.Pattern GIF_KEY = java.util.regex.Pattern.compile("gif\\.[a-z0-9]+\\.key");

    public static boolean vaultSecret(String key) {
        return VAULT_SECRETS.contains(key) || GIF_KEY.matcher(key).matches() || KeptSecrets.isKey(key);
    }

    /** Whether {@code value} may stand under {@code key}: a kept PIN or password its shape ({@link KeptSecrets}), a Telegram key its own. */
    private static boolean fits(String key, String value) {
        return KeptSecrets.isKey(key) ? KeptSecrets.fits(key, value) : TelegramKeyFormat.fits(key, value);
    }

    /** Whether the vault's {@code v} goes in under {@code k}: a kept PIN or password only when newer than this computer's. */
    private boolean takes(String k, String v) {
        return !KeptSecrets.isKey(k) || KeptSecrets.newer(k, holder(k).getProperty(k), v);
    }

    /** The vault's secrets set here. */
    public synchronized java.util.Map<String, String> vaultSecrets() {
        java.util.Map<String, String> out = new java.util.TreeMap<>();
        for (Properties p : new Properties[] {props, machine}) {
            for (String k : p.stringPropertyNames()) if (vaultSecret(k)) out.put(k, p.getProperty(k));
        }
        return out;
    }

    /**
     * The vault's secrets merged into these: the vault's win where both have one, and what only this computer has stays
     * (so a key typed here before opening the vault is never lost; a key cleared on another computer isn't cleared here
     * either). Any other key in {@code values} (it comes from the account) is ignored, and so is a Telegram key that isn't
     * one ({@link TelegramKeyFormat}), or a kept PIN not newer than this computer's or not of its shape. True when this computer's secrets now differ from {@code values}: they're to go up.
     */
    public synchronized boolean adoptVaultSecrets(java.util.Map<String, String> values) {
        values.forEach((k, v) -> {
            if (v != null && vaultSecret(k) && fits(k, v) && takes(k, v)) holder(k).setProperty(k, v);
        });
        save();
        return !vaultSecrets().equals(new java.util.TreeMap<>(values));
    }

    /** Whether {@code key} is this computer's alone (a session, a secret, a path here): never another's to set. */
    public static boolean staysHere(String key) {
        return staysOnThisMachine(key);
    }

    /**
     * Another computer's settings taken in key by key (merged in the cloud): a null value removes its key. A key of this
     * computer's is never taken in. Told once, as many; whether any changed.
     */
    public synchronized boolean adoptEntries(java.util.Map<String, @Nullable String> values) {
        boolean any = false;
        for (var e : values.entrySet()) {
            String k = e.getKey();
            String v = e.getValue();
            if (staysOnThisMachine(k)) continue;
            if (java.util.Objects.equals(holder(k).getProperty(k), v)) continue;
            if (v == null) holder(k).remove(k);
            else holder(k).setProperty(k, v);
            any = true;
        }
        if (any) {
            save();
            changed(null);
        }
        return any;
    }

    /** Another computer's settings in place of these (from the cloud), but for the keys {@code keepHere} holds on to. */
    public synchronized void replacePortable(java.util.Map<String, String> values, java.util.function.Predicate<String> keepHere) {
        props.stringPropertyNames().stream().filter(k -> !keepHere.test(k)).forEach(props::remove);
        values.forEach((k, v) -> { if (!keepHere.test(k) && !staysOnThisMachine(k)) props.setProperty(k, v); });
        save();
        changed(null);
    }

    @Override
    public synchronized String getString(String key, String def) { return holder(key).getProperty(key, def); }

    /** The stored value, or null when there's none. */
    @Override
    public synchronized @Nullable String getString(String key) { return holder(key).getProperty(key); }

    /** {@code key} unset, if it's set: looked at and changed under one lock (nothing written or told when it isn't). */
    @Override
    public synchronized void clear(String key) {
        if (holder(key).getProperty(key) != null) set(key, null);
    }

    @Override
    public synchronized void set(String key, @Nullable String value) {
        if (value == null) holder(key).remove(key);
        else holder(key).setProperty(key, value);
        save();
        changed(key);
    }

    private final java.util.List<java.util.function.Consumer<@Nullable String>> listeners = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * Told each key that changes, or null when many may have (settings from the cloud). Called with this object's lock
     * held: a listener only schedules its work, never waits on another lock.
     */
    @Override
    public void addListener(java.util.function.Consumer<@Nullable String> l) { listeners.add(l); }

    @Override
    public void removeListener(java.util.function.Consumer<@Nullable String> l) { listeners.remove(l); }

    private void changed(@Nullable String key) {
        for (java.util.function.Consumer<@Nullable String> l : listeners) l.accept(key);
    }

    /** The values of a comma-separated setting, in the order they were added; a copy. */
    public synchronized java.util.Set<String> getSet(String key) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>();
        for (String v : getString(key, "").split(",")) if (!v.isBlank()) out.add(v.strip());
        return out;
    }

    public synchronized void addToSet(String key, String value) {
        java.util.Set<String> now = getSet(key);
        if (now.add(value)) set(key, String.join(",", now));
    }

    /** The key goes away with its last value. */
    public synchronized void removeFromSet(String key, String value) {
        java.util.Set<String> now = getSet(key);
        if (now.remove(value)) set(key, now.isEmpty() ? null : String.join(",", now));
    }

    public void setBackend(@Nullable String backend) { set("session.backend", backend); }
    public @Nullable String userId() { return getString("matrix.userId"); }
    public @Nullable String accessToken() { return getString("matrix.accessToken"); }
    public @Nullable String deviceId() { return getString("matrix.deviceId"); }

    public synchronized void setMatrixSession(String homeserver, String userId, String accessToken, @Nullable String deviceId) {
        machine.setProperty("matrix.homeserver", homeserver);
        machine.setProperty("matrix.userId", userId);
        machine.setProperty("matrix.accessToken", accessToken);
        if (deviceId != null) machine.setProperty("matrix.deviceId", deviceId);
        machine.setProperty("session.backend", "matrix");
        save();
    }

    /** All four at once: this runs on the UI thread and each save reaches the disk. */
    public synchronized void setWindowGeometry(double width, double height, double x, double y) {
        machine.setProperty("window.width", Double.toString(width));
        machine.setProperty("window.height", Double.toString(height));
        machine.setProperty("window.x", Double.toString(x));
        machine.setProperty("window.y", Double.toString(y));
        save();
    }

    public synchronized void clearSession() {
        machine.stringPropertyNames().stream()
                .filter(k -> k.startsWith("matrix.") || k.startsWith("session."))
                .forEach(machine::remove);
        save();
    }

}
