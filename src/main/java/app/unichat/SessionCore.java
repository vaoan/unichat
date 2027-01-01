package app.unichat;

import app.unichat.api.CloudSync;
import app.unichat.autosave.AutoSave;
import app.unichat.bridge.BridgeStates;
import app.unichat.cloud.Cloud;
import app.unichat.cloud.CloudInputs;
import app.unichat.matrix.BridgeProvisioner;
import app.unichat.matrix.MatrixChatService;
import app.unichat.matrix.MatrixLogin;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.server.LocalServer;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.service.PreferencesFile;
import app.unichat.service.Session;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.stream.Collectors;

/**
 * The session as the core runs it, with a window or without one ({@code --core}): the local server's bridges, what the
 * chats save, the cloud and the service, started here and ended here. A window only watches it ({@link #onShown}).
 */
public final class SessionCore implements Session {
    /** Tells nothing: no window watches. */
    private static final Shown NOBODY = new Shown() { };

    private final ChatService svc;
    private volatile @Nullable Cloud cloud;
    /** The window watching; NOBODY with none. */
    private volatile Shown shown = NOBODY;
    /** The computer's side (the tray), told with a window or without: set by whoever runs the session. */
    private volatile Shown system = NOBODY;
    private volatile Runnable afterLogout = () -> { };
    /** Where the core's transcripts download this session's notes: taken back when it ends, or they held it for good. */
    private final java.util.function.Function<String, java.util.concurrent.CompletableFuture<java.nio.file.Path>> notes;

    private SessionCore(ChatService svc) {
        this.svc = svc;
        this.notes = url -> svc.media(url, 0, 0);
    }

    /** The session saved in the settings, made again (the demo or a Matrix login), the local server started if it has one; null: none. */
    public static @Nullable ChatService restore() {
        Settings s = Settings.get();
        if (s.localServer()) startLocalServer();
        String backend = s.backend();
        return switch (backend == null ? "" : backend) {
            case "demo" -> demo();
            case "matrix" -> MatrixLogin.fromSettings();
            default -> null;
        };
    }

    /** The demo keeps its choices and folders in the same files as the real service. */
    public static MockChatService demo() {
        return app.unichat.service.DemoOlderChats.of(new PreferencesFile(
                Settings.dataDir().resolve("preferences.json"), Settings.dataDir().resolve("server-seen.json")));
    }

    /** {@code svc}'s session running: its bridges, what it saves, its cloud (never the demo's, but for a snapshot), the service. */
    public static SessionCore start(ChatService svc) {
        return start(svc, s -> NOBODY);
    }

    /**
     * {@code svc}'s session running, with {@code system} told what it tells whether a window watches or not: the
     * computer's side (the tray's ring, the downloads' and sign-ins' notices, the cloud's lines), made for this session.
     */
    public static SessionCore start(ChatService svc, java.util.function.Function<Session, Shown> system) {
        if (Settings.get().localServer()) {
            LocalServer local = LocalServer.get();
            if (local != null) MatrixChatService.setBridgeProvisioner(provisioner(local));
        }
        SessionCore core = new SessionCore(svc);
        // The session's batch of files is kept on this computer (the demo's apart) and picks up where it was, window or
        // not: made first, before anything that could ask for it (the windows' views, their task bars) makes one in memory.
        var _ = app.unichat.service.UploadQueue.of(svc, app.unichat.service.UploadQueue.keptFile(svc.demo()));
        core.system = system.apply(core); // before the first thing told: the cloud's first round, the first download
        AutoSave.of(svc).setProgress(core.saving());
        app.unichat.stt.Transcripts.get().audioFrom(core.notes); // the core downloads what it transcribes
        if (looksForUpdates(svc)) { // with the core's settings, a window alone or not
            app.unichat.update.UpdateChecker.get().start();
            app.unichat.update.BridgeChecker.get().start(app.unichat.server.InstalledBridges::here, app.unichat.server.InstalledBridges.repos());
        }
        if (!svc.demo() || System.getProperty("unichat.snapshot") != null) core.startCloud();
        app.unichat.service.WindowViews.of(svc).useSession(core); // the settings sign out of it and draw its cloud
        svc.start();
        return core;
    }

    /**
     * Stops the local server, if one, off the calling thread, then runs {@code after}: a core alone ends only once its
     * bridges have stopped.
     */
    static void thenAfter(@Nullable Runnable stopLocal, Runnable after) {
        if (stopLocal == null) {
            after.run();
            return;
        }
        Thread.ofVirtual().start(() -> {
            try {
                stopLocal.run();
            } finally {
                after.run();
            }
        });
    }

    /** Whether this session's core asks GitHub for a newer Unichat. */
    static boolean looksForUpdates(ChatService svc) {
        return !svc.demo() && System.getProperty("unichat.snapshot") == null; // diagnostics never ask GitHub
    }

    /** {@code r} runs once the session signed out (a core alone then ends). */
    public void afterLogout(Runnable r) { afterLogout = r; }

    @Override public @Nullable CloudSync cloud() { return cloud; }

    @Override public void onShown(@Nullable Shown s) { shown = s == null ? NOBODY : s; }

    /** The sign-out on its way: asked again meanwhile (the "signed out" it tells makes listeners ask), it is this one. */
    private @Nullable CompletableFuture<Void> loggingOut;

    @Override
    public synchronized CompletableFuture<Void> logout() {
        CompletableFuture<Void> going = loggingOut;
        if (going != null) return going;
        CompletableFuture<Void> started = new CompletableFuture<>();
        loggingOut = started;
        letGo();
        // What's still waiting to go is sent first (seconds at most), whoever asked to sign out.
        var _ = CompletableFuture.runAsync(app.unichat.service.SignOutWaits::finishAll, r -> Thread.ofVirtual().start(r))
                .thenCompose(v -> svc.logout()).<@Nullable Void>handle((v, err) -> {
            if (err != null) System.err.println("Signing out: " + err);
            svc.stop();
            Settings.get().clearSession();
            LocalServer local = null;
            if (Settings.get().localServer()) {
                Settings.get().setLocalServer(false);
                MatrixChatService.setBridgeProvisioner(null);
                local = LocalServer.get();
            }
            thenAfter(local == null ? null : local::stop, afterLogout);
            return null;
        }).whenComplete((v, err) -> {
            if (err != null) started.completeExceptionally(err);
            else started.complete(null);
        });
        return started;
    }

    /**
     * The core ending (quitting, one program or two): what's still waiting to go is sent first, as written (seconds at
     * most), while the windows' views that hold it are still here; then the session stops.
     */
    @Override
    public void stop() {
        app.unichat.service.SignOutWaits.finishAll();
        letGo();
        svc.stop();
    }

    /** What outlives the session lets it go, signed out or stopped: none of them keeps its service. */
    private void letGo() {
        app.unichat.service.WindowViews.forget(svc); // the windows' bars hear nothing of a session ending: their roles go with it
        app.unichat.service.UploadQueue.forget(svc); // its batch is tried no more through the service going, and stays for the next start
        app.unichat.stt.Transcripts.get().audioGone(notes);
        stopCloud();
    }

    /** {@code what} told to the computer's side, then to the window watching (the one there now). */
    private void tell(Consumer<Shown> what) {
        what.accept(system);
        what.accept(shown);
    }

    private void stopCloud() {
        Cloud c = cloud;
        cloud = null;
        if (c != null) c.stop();
    }

    /** What the chats save, told to the window; what was just saved goes up now, not at the cloud's next round. */
    AutoSave.Progress saving() {
        return new AutoSave.Progress() {
            @Override public void changed(int done, int total) { tell(s -> s.downloads(done, total)); }

            @Override public void finished(int saved, Chat chat) {
                tell(s -> s.downloadsDone(saved, chat));
                Cloud c = cloud;
                if (c != null) { var _ = c.syncNow(); }
            }

            @Override public void failed(String what, Chat chat, @Nullable String messageId, String why) {
                tell(s -> s.downloadFailed(what, chat, messageId, why));
            }
        };
    }

    private void startCloud() {
        AutoSave save = AutoSave.of(svc);
        SignInTold told = new SignInTold(line -> tell(s -> s.toast(line)), (title, body, state) -> tell(s -> s.signInNotice(title, body, state)));
        Cloud c = Cloud.create(Settings.dataDir(), svc::preferencesJson, svc::adoptPreferences, app.unichat.service.SettingsAdopted::apply,
                save::folders,
                new CloudInputs.Texts(AutoSave.textsDir(), AutoSave::isTextCopy, save::textsArrived),
                new CloudInputs.Personal(app.unichat.service.PinnedMessages.get()::json, app.unichat.service.PinnedMessages.get()::adopt,
                        Settings.get().dir().resolve("transcripts"), () -> signedHere(svc), SessionCore::sharedSessions,
                        signInFrom(svc, told)), CloudKept.of(svc));
        cloud = c;
        handOver(svc, c.handoffs(), c::computers, told);
        // What a chat says goes up as soon as it's kept, and looking at a deleted message asks the other computers first.
        save.setTextSync(() -> { var _ = c.textsNow(); }, c::textsNow);
        c.addListener(() -> {
            tell(Shown::cloudChanged);
            if (c.settingsHeard()) settled(svc);
        });
        c.start(Duration.ofMinutes(1));
    }

    /** The choices are as the cloud has them: told to a service that acts on what's archived (Matrix's), once is enough. */
    public static void settled(ChatService svc) {
        if (svc instanceof MatrixChatService m) m.preferencesSettled();
    }

    /** Installs whatever is missing and starts the local server in the background; the sync connects once it answers. */
    private static void startLocalServer() {
        LocalServer local = LocalServer.get();
        if (local == null) return;
        Thread.ofVirtual().name("local-server").start(() -> {
            try {
                local.ensureRunning(msg -> { });
            } catch (Exception e) {
                System.err.println("Local server failed to start: " + e);
            }
        });
    }

    /**
     * What the vault carries, handed to a service that signs in through bridges (the demo has none); each end told.
     * {@code own} (this computer's working sessions as the round read them) goes first: one that differs takes the vault's.
     */
    static java.util.function.BiConsumer<List<SharedSession>, List<SharedSession>> signInFrom(ChatService svc, Consumer<SignInOutcome> ended) {
        return (sessions, own) -> {
            app.unichat.service.BridgeAccess b = svc.bridgeAccess();
            if (b == null) return;
            b.sharedSignIn().carried(sessions.stream().map(SharedSession::key).collect(Collectors.toSet()));
            b.sharedSignIn().here(own);
            // One by one, so each is told as it ends (the service signs them in one at a time, in this order).
            for (SharedSession s : sessions) {
                var _ = b.signInShared(List.of(s)).thenAccept(outcomes -> outcomes.forEach(ended));
            }
        };
    }

    /**
     * Telegram handed to a service that signs in through bridges (the demo has none): asked in from, or letting in, the
     * person's other computers through the vault's {@code box}; what ends is told.
     */
    static void handOver(ChatService svc, app.unichat.support.HandoffBox box, java.util.function.Supplier<List<app.unichat.api.Computer>> others,
                         SignInTold told) {
        app.unichat.service.BridgeAccess b = svc.bridgeAccess();
        if (b != null) b.sharedSignIn().handOver(new app.unichat.service.Handover(box, others, told, told::telegram));
    }

    /** Each cookie/token bridge's logins on this computer's own server, for the vault's sessions; none without one. */
    private static Map<String, List<SharedSession>> sharedSessions() {
        LocalServer local = Settings.get().localServer() ? LocalServer.get() : null;
        return local == null ? Map.of() : local.sharedSessions();
    }

    /** {@code bridge}'s web cookies from its first working login on this computer's server, for a link of that site. */
    static java.util.Optional<Map<String, String>> webCookies(String bridge) {
        return webCookies(bridge, sharedSessions());
    }

    /** The same among {@code sessions}: a removed account has none, a login that isn't one of the site's is skipped. */
    static java.util.Optional<Map<String, String>> webCookies(String bridge, Map<String, List<SharedSession>> sessions) {
        return sessions.getOrDefault(bridge, List.of()).stream().filter(s -> !s.gone())
                .map(s -> app.unichat.bridge.SessionFields.webCookies(bridge, s.fields())).flatMap(java.util.Optional::stream).findFirst();
    }

    /** What is signed in on this computer, for its file in the vault: each account's network, its name here, and whether it works. */
    private static List<app.unichat.api.Computer.Signed> signedHere(ChatService svc) {
        return svc.accounts().stream().map(SessionCore::signed).toList();
    }

    /**
     * One account as this computer's file says it; Telegram's with its login's id at the bridge (the account's own id there),
     * by which a computer let in from here checks it got this same account ({@code matrix/TelegramAsk}).
     */
    static app.unichat.api.Computer.Signed signed(app.unichat.model.Account a) {
        String telegram = a.network().protocolId() + ":";
        String id = a.network() == Network.TELEGRAM && a.id().startsWith(telegram) ? a.id().substring(telegram.length()) : null;
        return new app.unichat.api.Computer.Signed(a.network().protocolId(), app.unichat.service.Accounts.name(a),
                a.status() == app.unichat.model.AccountStatus.CONNECTED, id);
    }

    /** Adding a network on the local server installs and starts its bridge first. */
    private static BridgeProvisioner provisioner(LocalServer local) {
        return new BridgeProvisioner() {
            @Override public void ensure(Network n) throws Exception {
                local.ensureBridge(n.protocolId(), n.displayName(), msg -> { });
            }

            @Override public boolean provides(Network n) { return local.provides(n.protocolId()); }

            @Override public @Nullable String provisioningUrl(Network n) { return local.provisioningUrl(n.protocolId()); }

            @Override public BridgeStates states() { return local.states(); }

            @Override public void loggedOut(Network n) { local.loggedOut(n.protocolId()); }

            @Override public void reconfigure(Network n, Consumer<String> progress) throws Exception {
                local.reconfigureBridge(n.protocolId(), n.displayName(), progress);
            }

            @Override public void rewrite(Network n) throws Exception { local.rewriteBridgeConfig(n.protocolId()); }
        };
    }
}
