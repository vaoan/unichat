package app.unichat.server;

import app.unichat.api.LocalBridges;

import app.unichat.support.HttpClients;
import app.unichat.support.Requests;
import app.unichat.support.BundledTools;
import app.unichat.settings.Settings;
import app.unichat.bridge.BridgePorts;
import app.unichat.bridge.ChatLimits;
import app.unichat.bridge.BridgeStates;
import app.unichat.bridge.LoginsCache;
import app.unichat.support.I18n;
import app.unichat.support.SharedSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The personal server on this computer, with no Docker: installs whatever is missing (homeserver shipped with
 * the app, bridges downloaded on demand), writes the configs, starts and supervises the processes and owns the
 * account Unichat signs in with. See docs/NATIVE-SERVER.md.
 */
public final class LocalServer {
    public static final int PORT = 8008;
    public static final String URL = "http://127.0.0.1:" + PORT;
    /** How long the homeserver may take to answer a registration. */
    static final Duration ANSWER = Duration.ofSeconds(60);
    static final String DOMAIN = "localhost";
    static final String USER = "yo";
    /** The homeserver's process, as the supervisor and the watchdog know it. */
    static final String HOMESERVER = "tuwunel";
    /** The longest a homeserver just started takes to answer. */
    private static final Duration HOMESERVER_LIMIT = Duration.ofSeconds(90);
    /** How many times a homeserver that keeps ending is started again before it's said not to answer. */
    static final int HOMESERVER_RESTARTS = 2;
    /** How long tuwunel has to end once asked before it's killed: a kill can lose what it already answered (tuwunel issue 649). */
    static final Duration HOMESERVER_GRACE = Duration.ofSeconds(30);
    /** The longest stopping the server can take: the bridges together, then tuwunel with its grace ({@link Supervisor#stopAll}). */
    public static final Duration LONGEST_STOP = Watchdog.ROUND_WAIT.plus(Supervisor.longestStop(HOMESERVER_GRACE));

    private static @Nullable LocalServer instance;

    private final Platform platform;
    private final Path dir;
    private final Manifest manifest;
    private final BinaryStore store;
    private final ServerSecrets secretsFile;
    private final BridgeInstaller installer;
    private final Supervisor supervisor;
    private final MetaSessions metaSessions;
    /** Each cookie/token bridge's working logins, for the vault (a second computer). */
    private final BridgeSessions bridgeSessions;
    /** Set under the lock; the watchdog reads it without it (watched()). */
    private volatile boolean running;
    /** A stop waits for the watchdog without this server's lock, and what a round would start gives up once it began. */
    private final StopGate gate = new StopGate(this);
    /** Live connection state of every bridge account, reported by the bridges themselves. */
    private final BridgeStates states = new BridgeStates();
    private final StatusEndpoint statusEndpoint = new StatusEndpoint(states, this::asToken);
    private final Map<String, String> asTokens = new java.util.concurrent.ConcurrentHashMap<>();
    private final Watchdog watchdog;
    /** Which bridges run: a bridge with no account waits until its sign-in is opened. */
    private final BridgeLauncher bridges;
    /** The thread inside {@link #reconfigureBridge}, which {@link #stop} interrupts; null when none. */
    private volatile @Nullable Thread reconfiguring;

    private LocalServer(Platform platform) {
        this.platform = platform;
        this.dir = platform.dataDir();
        this.manifest = Manifest.bundled();
        this.store = new BinaryStore(dir.resolve("bin"), platform, manifest);
        this.secretsFile = new ServerSecrets(dir, platform.ownFolder());
        this.installer = new BridgeInstaller(dir, store, manifest);
        this.supervisor = new Supervisor(dir.resolve("run"));
        supervise(supervisor);
        Map<String, Integer> ports = new java.util.HashMap<>(BridgePorts.BRIDGE_PORTS);
        ports.put(HOMESERVER, PORT);
        this.bridges = new BridgeLauncher(new BridgeProcesses(), new BridgeDemand(this::hasAccount,
                b -> HttpProbe.answers(HttpClients.Kind.LOCAL.client(), Objects.requireNonNull(BridgePorts.BRIDGE_PORTS.get(b),
                        "bridges.active names only bridges this server provides, each with its port"), Duration.ofSeconds(3), HttpProbe.Up.ALIVE),
                Duration.ofMillis(500), Duration.ofSeconds(60)), this::usableBridges);
        this.metaSessions = new MetaSessions(dir, MetaSessions::redirecting, this::restoreSession);
        this.bridgeSessions = new BridgeSessions(dir, states); // each bridge's database, with the states its bridge reports
        this.watchdog = watchdog(supervisor, ports, this::watched, states, Internet::reachable, Internet::addresses, metaSessions,
                app.unichat.support.Storage.SHARED);
        // Whatever way Unichat ends (Salir, ⌘Q, logout of the Mac, kill), its server and bridges end with it: the watchdog
        // first, so no round of its starts one again meanwhile.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            watchdog.stop();
            supervisor.stopAll();
        }, "local-server-shutdown"));
    }

    /** tuwunel has its own grace, and stops after the bridges, which depend on it. */
    static void supervise(Supervisor supervisor) {
        supervisor.grace(HOMESERVER, HOMESERVER_GRACE);
        supervisor.stopLast(HOMESERVER);
    }

    /**
     * The watchdog's restarts and pauses go through the supervisor's grace: asked to end, killed only if it hangs. It
     * watches the computer's addresses too, to start over a bridge a change of network left reconnecting.
     */
    static Watchdog watchdog(Supervisor supervisor, Map<String, Integer> ports, java.util.function.Supplier<Iterable<String>> watched,
                             BridgeStates states, java.util.function.BooleanSupplier internet,
                             java.util.function.Supplier<Set<String>> addresses, Watchdog.SessionKeeper keeper,
                             app.unichat.support.Storage storage) {
        Watchdog w = new Watchdog(ports, watched, states, (name, why) -> supervisor.restart(name), supervisor::pauseAll, internet,
                keeper, storage);
        w.addresses(addresses);
        return w;
    }

    /**
     * A sign-in or a bridge's restart on a nearly full disk is refused with why, rather than start what the watchdog would
     * stop again.
     */
    static void refuseOnLowDisk(app.unichat.support.Storage storage) throws IOException {
        // Refused in the person's words: whoever asked (the sign-in, "Load older chats", Telegram's keys) shows it as it is.
        if (storage.low()) throw new app.unichat.support.BridgeRefused(app.unichat.support.Storage.signInRefusedText(storage.free()));
    }

    /** This computer's bridges as the window asks for them: none while there's no local server. */
    public static final LocalBridges BRIDGES = new LocalBridges() {
        @Override public boolean available() { return get() != null; }
        @Override public void restartBridge(String bridge) throws IOException, InterruptedException {
            LocalServer local = get();
            if (local != null) local.restartBridge(bridge, msg -> { });
        }
    };

    /** Null on systems the native stack doesn't support (Intel Mac, Linux). */
    public static synchronized @Nullable LocalServer get() {
        if (instance == null) {
            Platform p = Platform.current();
            if (p != null) instance = new LocalServer(p);
        }
        return instance;
    }

    public Path dir() { return dir; }

    /**
     * Each cookie/token bridge's logins here, the values of the working ones included ({@link BridgeSessions}); a bridge
     * whose database couldn't be read is left out. Not under this server's lock: it only reads the bridges' databases.
     */
    public Map<String, List<SharedSession>> sharedSessions() {
        return bridgeSessions.read(Instant.now());
    }

    /** What the bridges report about their accounts (live; listeners run on a background thread). */
    public BridgeStates states() { return states; }

    /** From the watchdog's round (MetaSessions): a stop begun meanwhile wins, before and after the lock. */
    private void restoreSession(String bridge) {
        gate.unlessStopping(() -> {
            try {
                if (!running || !bridges.mayRestart(bridge)) return;
                supervisor.stop(bridge);
                metaSessions.restore(bridge);
                states.restarting(bridge, BridgeStates.now());
                startBridge(bridge);
            } catch (IOException e) {
                System.err.println("Could not restart " + bridge + " with its session: " + e.getClass().getSimpleName());
            }
        });
    }

    /** The processes that should be up: the server and the bridges meant to run. */
    private Iterable<String> watched() {
        List<String> out = new ArrayList<>();
        if (supervisor.isRunning(HOMESERVER) || running) out.add(HOMESERVER);
        out.addAll(bridges.watched());
        return out;
    }

    /** Whether {@code bridge} has an account, so it starts at launch ({@link AccountCheck}). */
    private boolean hasAccount(String bridge) {
        return AccountCheck.hasAccount(Settings.get().getString(LoginsCache.key(bridge)),
                BridgeConfig.database(dir.resolve(bridge), bridge));
    }

    /** A bridge's as_token, from its registration (it authorizes the bridge's status reports). */
    private @Nullable String asToken(String bridge) {
        if (!BridgePorts.BRIDGE_PORTS.containsKey(bridge)) return null;
        return asTokens.computeIfAbsent(bridge, b -> {
            try {
                return BridgeConfig.read(Files.readString(dir.resolve(b).resolve("registration.yaml"))).path("as_token").asText(null);
            } catch (IOException e) {
                return null;
            }
        });
    }

    /** The bridge's login API (bridgev2 bridges serve it on their appservice port); null for legacy bridges. */
    public @Nullable String provisioningUrl(String bridge) {
        Integer port = BridgePorts.BRIDGE_PORTS.get(bridge);
        return port == null || BridgeInstaller.LEGACY_BRIDGES.contains(bridge) ? null : "http://127.0.0.1:" + port + "/_matrix/provision";
    }

    /** Whether this server can install {@code bridge} here (pinned in versions.env and built for it, with a known port). */
    public boolean provides(String bridge) {
        return BridgePorts.BRIDGE_PORTS.containsKey(bridge) && manifest.builds(bridge, platform);
    }

    /** Login of the account on this server: {user, password}. Available after {@link #ensureRunning}. */
    public synchronized String[] credentials() throws IOException {
        Properties s = secretsFile.load();
        return new String[]{s.getProperty("user"), s.getProperty("password")};
    }

    /**
     * Installs what's missing, starts the server and the bridges in use that have an account, and creates the account the first
     * time. Blocking (call off the FX thread); {@code progress} gets short status lines for the person (I18n).
     */
    public synchronized void ensureRunning(Consumer<String> progress) throws IOException, InterruptedException {
        gate.open();
        Properties secrets = secretsFile.load();
        if (!running) supervisor.reapOrphans();
        Files.createDirectories(dir.resolve("appservices"));
        progress.accept(I18n.t("server.preparing"));
        installHomeserver();
        installLibolm();
        HomeserverConfig.writeDoublePuppet(dir, secrets.getProperty("double_puppet_token"), DOMAIN);
        if (activeBridges().contains("telegram") && !TelegramKeys.saved()) {
            System.err.println("Telegram not started: no valid API keys (Settings → Networks)");
        }
        bridges.prepareAtLaunch(progress);
        HomeserverConfig.write(dir, PORT, DOMAIN, secrets.getProperty("registration_token"));

        if (!supervisor.isRunning(HOMESERVER)) startHomeserver(progress);
        ensureAccount(secrets);
        bridges.launch();
        // Stopped meanwhile (a logout or quit waited for this lock): nothing to watch, and no watchdog left behind.
        if (gate.stopping()) return;
        running = true;
        watchdog.start();
    }

    /**
     * Makes {@code bridge} available before signing in to that network: downloads it the first time, registers
     * it with the server (a restart of a few seconds), starts it and waits until it answers: from then on it runs,
     * account or not. Blocking.
     */
    public synchronized void ensureBridge(String bridge, String network, Consumer<String> progress) throws IOException, InterruptedException {
        if (!provides(bridge)) throw new IOException(I18n.t("server.networkUnavailable", bridge));
        refuseOnLowDisk(app.unichat.support.Storage.SHARED);
        if (!running) ensureRunning(progress);
        Set<String> active = activeBridges();
        if (!active.contains(bridge)) {
            prepareBridge(bridge, secretsFile.load(), progress);
            active.add(bridge);
            Files.writeString(dir.resolve("bridges.active"), String.join(" ", active));
            // tuwunel reads appservice registrations at startup.
            progress.accept(I18n.t("server.restarting"));
            supervisor.stop(HOMESERVER);
            startHomeserver(progress);
        }
        progress.accept(I18n.t("server.waitingBridge"));
        bridges.open(bridge, network, progress);
    }

    /**
     * New chat limits for {@code bridge}: rewrites its config, restarts it alone and returns once it answers
     * ({@link BridgeLauncher#reconfigure}). Blocking, at most the minute a sign-in waits.
     */
    public synchronized void reconfigureBridge(String bridge, String network, Consumer<String> progress)
            throws IOException, InterruptedException {
        if (!running) throw new app.unichat.support.BridgeRefused(I18n.t("server.bridgeNotInUse", network));
        refuseOnLowDisk(app.unichat.support.Storage.SHARED);
        reconfiguring = Thread.currentThread(); // NOPMD: UnusedAssignment, stop() reads it on the thread that quits
        try {
            bridges.reconfigure(bridge, network, progress);
        } finally {
            reconfiguring = null;
        }
    }

    /** Writes {@code bridge}'s config from the settings again, without restarting it ({@link BridgeLauncher#rewrite}). */
    public synchronized void rewriteBridgeConfig(String bridge) throws IOException, InterruptedException {
        bridges.rewrite(bridge, msg -> { });
    }

    /** The person logged out of {@code bridge}'s last account (the bridge confirmed it): it stops. */
    public synchronized void loggedOut(String bridge) {
        bridges.loggedOut(bridge);
    }

    /** {@link BridgeLauncher}'s hands: this server's supervisor, configs and account states. */
    private final class BridgeProcesses implements BridgeLauncher.Processes {
        @Override public boolean isRunning(String b) { return supervisor.isRunning(b); }

        @Override public void prepare(String b, Consumer<String> progress) throws IOException, InterruptedException {
            prepareBridge(b, secretsFile.load(), progress);
        }

        @Override public void start(String b) throws IOException { startBridge(b); }

        @Override public void stop(String b) { supervisor.stop(b); }

        @Override public void restarting(String b) { states.restarting(b, BridgeStates.now()); }

        @Override public Path log(String b) { return dir.resolve(b).resolve("bridge.log"); }

        @Override public Path config(String b) { return dir.resolve(b).resolve("config.yaml"); }

        @Override public void clearOneShotLimits() { ChatLimits.clearOneShots(k -> Settings.get().set(k, null)); }
    }

    /**
     * Stops everything. A reconfigure waiting for its bridge holds the lock up to a minute: it's interrupted first. The
     * watchdog stops before the lock is taken: its round may be waiting for that lock (bringing a session back), and a
     * stop holding it while waiting for the round never ended (nor the shutdown hook behind it).
     */
    public void stop() {
        gate.stop(() -> {
            Thread waiting = reconfiguring;
            if (waiting != null) waiting.interrupt();
            watchdog.stop();
        }, this::stopAll);
    }

    /** Holding the lock ({@link StopGate#stop}); a watchdog a start still going had begun meanwhile is cancelled too. */
    private void stopAll() {
        watchdog.cancel();
        supervisor.stopAll();
        statusEndpoint.stop();
        running = false;
    }

    // ---------------------------------------------------------------- pieces

    private void prepareBridge(String b, Properties secrets, Consumer<String> progress) throws IOException, InterruptedException {
        BridgeInstaller.TelegramApi telegram = b.equals("telegram") && TelegramKeys.saved()
                ? new BridgeInstaller.TelegramApi(TelegramKeys.apiId().strip(), TelegramKeys.apiHash().strip()) : null;
        // Nothing starts the bridge while its config is written and its setup commands run (Windows refuses a rename
        // over a config another process reads: a crash's restart or the watchdog's).
        supervisor.settingUp(b, () -> installer.prepare(b, secrets.getProperty("double_puppet_token"), statusEndpoint.url(b), telegram, progress));
    }

    private void startHomeserver(Consumer<String> progress) throws IOException, InterruptedException {
        progress.accept(I18n.t("server.starting"));
        Path hs = dir.resolve("tuwunel");
        // Old Discord attachments go before the bridge starts (it must not be using its database meanwhile).
        List<String> oldDiscord = List.of();
        if (!supervisor.isRunning("discord")) {
            int days = Settings.get().discordMediaDays();
            List<String> old = MediaPrune.takeOldDiscordAttachments(BridgeConfig.database(dir.resolve("discord"), "discord"),
                    days == 0 ? null : Duration.ofDays(days), Instant.now());
            if (!old.isEmpty()) System.err.println("Discord: deleting " + old.size() + " old attachments");
            oldDiscord = old;
        }
        startHomeserverProcess(supervisor, store.path(HOMESERVER), hs, oldDiscord);
        if (homeserverAnswers(supervisor, PORT)) return;
        throw new IOException(I18n.t("server.noAnswer", hs.resolve("tuwunel.log")));
    }

    /**
     * Whether a homeserver just started may still answer: it runs, or it ended and the supervisor starts it again (it
     * always does, after a wait). Ended again after {@link #HOMESERVER_RESTARTS} new starts, it won't: waiting the rest of
     * the limit would only hold the server's lock.
     */
    static boolean mayStillAnswer(boolean running, int restarts) {
        return running || restarts < HOMESERVER_RESTARTS;
    }

    /**
     * Starts tuwunel ({@code program}) with the config in {@code hs}, this start's console commands ({@link MediaPrune})
     * and its allocator's settings ({@link BridgeEnv}), which the supervisor keeps for its restarts.
     */
    static void startHomeserverProcess(Supervisor supervisor, Path program, Path hs, List<String> oldDiscord) throws IOException {
        List<String> command = new ArrayList<>(List.of(program.toString(), "-c", hs.resolve("tuwunel.toml").toString()));
        command.addAll(MediaPrune.executeArguments(oldDiscord));
        supervisor.start(HOMESERVER, hs, command, hs.resolve("tuwunel.log"), BridgeEnv.forService(HOMESERVER));
    }

    /**
     * Whether the homeserver just started answers on {@code port} within {@link #HOMESERVER_LIMIT}, through the
     * supervisor's restarts; given up once it can't any more ({@link #mayStillAnswer}).
     */
    static boolean homeserverAnswers(Supervisor supervisor, int port) throws InterruptedException {
        return Waiting.until(() -> HttpProbe.answers(HttpClients.Kind.LOCAL.client(), port, Duration.ofSeconds(3), HttpProbe.Up.READY),
                () -> mayStillAnswer(supervisor.isRunning(HOMESERVER), supervisor.restarts(HOMESERVER)), HOMESERVER_LIMIT,
                Duration.ofMillis(500));
    }

    private void startBridge(String b) throws IOException {
        Path bd = dir.resolve(b);
        BridgeCapabilities.beforeStart(b, bd); // not running yet: its database is ours for a moment
        supervisor.start(b, bd, bridgeCommand(store.path(b), app.unichat.support.Os.windows()), bd.resolve("bridge.log"),
                BridgeEnv.forService(b));
    }

    /**
     * How a bridge is started. On Windows it's told not to save its config ({@code -n}): several can't there (see
     * {@link BridgeInstaller#adoptUnsaved}), and each start would say so and leave another copy of it in its folder. What
     * it adds to the config in memory still holds; Unichat writes the file.
     */
    static List<String> bridgeCommand(Path program, boolean windows) {
        return windows ? List.of(program.toString(), "-n", "-c", "config.yaml") : List.of(program.toString(), "-c", "config.yaml");
    }

    /** Registers the account the first time (registration-token flow, two requests). */
    private void ensureAccount(Properties secrets) throws IOException, InterruptedException {
        if ("yes".equals(secrets.getProperty("account_created"))) return;
        ObjectMapper json = new ObjectMapper();
        ObjectNode body = json.createObjectNode()
                .put("username", secrets.getProperty("user"))
                .put("password", secrets.getProperty("password"))
                .put("inhibit_login", true);
        JsonNode first = postJson("/_matrix/client/v3/register", body);
        if ("M_USER_IN_USE".equals(first.path("errcode").asText())) {
            markAccountCreated(secrets);
            return;
        }
        body.putObject("auth").put("type", "m.login.registration_token")
                .put("token", secrets.getProperty("registration_token"))
                .put("session", first.path("session").asText(""));
        JsonNode done = postJson("/_matrix/client/v3/register", body);
        if (!done.has("user_id")) throw new IOException(I18n.t("server.accountFailed", done));
        markAccountCreated(secrets);
    }

    private void markAccountCreated(Properties secrets) throws IOException {
        secrets.setProperty("account_created", "yes");
        secretsFile.save(secrets);
    }

    private JsonNode postJson(String path, JsonNode body) throws IOException, InterruptedException {
        return postJson(URI.create(URL + path), body, ANSWER);
    }

    /**
     * {@code body} posted to {@code url} on this computer, its JSON answer. Within {@code answer}: the shared local
     * client has no connect timeout (a port here answers or refuses at once), and a server that never answers ends in a
     * timeout, never a start that hangs.
     */
    static JsonNode postJson(URI url, JsonNode body, Duration answer) throws IOException, InterruptedException {
        HttpResponse<String> r = HttpClients.Kind.LOCAL.client().send(Requests.to(url).timeout(answer)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
        return new ObjectMapper().readTree(r.body());
    }

    /**
     * The bridges in use that can run: Telegram without valid keys is left out, so one network's missing keys never
     * keep the server and the other networks from starting.
     */
    private Set<String> usableBridges() throws IOException {
        Set<String> out = new LinkedHashSet<>(activeBridges());
        if (!TelegramKeys.saved()) out.remove("telegram");
        return out;
    }

    /**
     * Applies new settings to a bridge in use: one that runs restarts with them, one that couldn't run before and has an
     * account (Telegram once its keys are saved) starts. Blocking.
     */
    public synchronized void restartBridge(String bridge, Consumer<String> progress) throws IOException, InterruptedException {
        if (!running) return;
        refuseOnLowDisk(app.unichat.support.Storage.SHARED);
        bridges.applySettings(bridge, progress);
    }

    private Set<String> activeBridges() throws IOException {
        Path f = dir.resolve("bridges.active");
        Set<String> out = new LinkedHashSet<>();
        if (Files.exists(f)) {
            for (String b : Files.readString(f).strip().split("\\s+")) if (!b.isBlank()) out.add(b);
        }
        return out;
    }

    /**
     * The homeserver shipped with the app; a package built without it (it happened: package.sh) keeps the copy
     * already installed, or downloads Unichat's build of that version, so the server still starts.
     */
    private void installHomeserver() throws IOException, InterruptedException {
        Path shipped;
        try {
            shipped = bundledHomeserver();
        } catch (IOException missing) {
            System.err.println("tuwunel isn't in this package; using the installed copy or the natives release");
            store.install(manifest.tuwunel());
            return;
        }
        store.installBundled("tuwunel", shipped, manifest.tuwunelVersion());
    }

    /** The homeserver shipped with the app. -Dunichat.tuwunelBin wins (development). */
    private Path bundledHomeserver() throws IOException {
        return bundled("tuwunel" + platform.exeSuffix(), "unichat.tuwunelBin");
    }

    /** A file shipped inside the app ({@link BundledTools#appFile}); {@code -D<override>} wins during development. */
    private Path bundled(String file, String override) throws IOException {
        String o = System.getProperty(override);
        if (o != null) return Path.of(o);
        Path f = BundledTools.appFile(file);
        if (f != null && Files.exists(f)) return f; // exists, not executable: libolm isn't
        throw new IOException(I18n.t("server.missingFile", file));
    }

    /**
     * macOS: the official bridge binaries link @rpath/libolm.3.dylib and look next to themselves (Homebrew no
     * longer has it). Unichat ships one (native/build-libolm.sh); bridge encryption is off, it's only loaded.
     */
    private void installLibolm() throws IOException {
        if (platform != Platform.MAC_ARM64) return;
        store.installBundled("libolm.3.dylib", bundled("libolm.3.dylib", "unichat.libolm"), LIBOLM_VERSION);
    }

    static final String LIBOLM_VERSION = "3.2.16";
}
