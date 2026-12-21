package app.unichat;

import app.unichat.matrix.MatrixLogin;
import app.unichat.matrix.BridgeProvisioner;
import app.unichat.matrix.MatrixChatService;
import app.unichat.model.Network;
import app.unichat.bridge.BridgeStates;
import app.unichat.server.LocalServer;
import app.unichat.server.LogFiles;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.service.PreferencesFile;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import app.unichat.support.ScreenAway;
import app.unichat.support.Seen;
import app.unichat.ui.AwayRelease;
import app.unichat.ui.Browser;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.ui.desktop.MacScreen;
import app.unichat.ui.desktop.TrayReopen;
import app.unichat.ui.desktop.WindowsScreen;
import app.unichat.ui.login.LoginView;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.ui.desktop.MacQuit;
import app.unichat.ui.MainView;
import app.unichat.ui.SessionAlerts;
import app.unichat.ui.desktop.Notifier;
import app.unichat.ui.Theme;
import app.unichat.update.UpdateChecker;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.image.Image;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;

import java.io.InputStream;

/** Chooses login vs. main view, owns the window, tray icon and the active {@link ChatService}. */
public final class UnichatApp extends Application {
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Scene scene;
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Notifier notifier;
    /** The session's service; null on the login screen and after logging out. */
    private volatile @Nullable ChatService service;
    /** The main window's view, let go while the window is closed a while and built again on opening. */
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private AwayRelease window;
    /** The session's notifications and unread count, with the window's view or without it; null on the login screen. */
    private @Nullable SessionAlerts alerts;
    /** The person's own storage, kept up to date while a real session runs; null in the demo. */
    private app.unichat.cloud.@Nullable Cloud cloud;
    /** The page in the browser asked for with --web-front, while a session runs. */
    private app.unichat.wire.@Nullable WireServer webFront;

    public static void main(String[] args) {
        if (System.getProperty("unichat.snapshot") != null) {
            // Diagnostics never touch the screen: JavaFX's headless platform draws the PNG, and no menu-bar icon,
            // notification or window appears while the person is working.
            System.setProperty("glass.platform", "Headless");
            System.setProperty("prism.order", "sw");
            System.setProperty("java.awt.headless", "true");
        } else {
            System.setProperty("java.awt.headless", "false");
        }
        launch(args);
    }

    @Override
    public void start(Stage primary) {
        stage = primary;
        CoreWiring.useTheRealCore(); // the core's roles, before any window asks for them
        Recovery.watchUi(); // a window that stops answering starts Unichat again
        // A full disk stops messages with no other sign. Not for a snapshot: the screen it shows mustn't hang on this disk.
        if (System.getProperty("unichat.snapshot") == null) app.unichat.support.Storage.SHARED.watch(Settings.dataDir());
        Thread.ofVirtual().name("anim-sweep").start(app.unichat.codec.AnimDump::sweep); // what a restart mid-decode left
        // -Dunichat.language (tests, snapshots) wins over what was chosen in Ajustes.
        I18n.use(System.getProperty("unichat.language", Settings.get().language()));
        stage.setTitle("Unichat");
        stage.setMinWidth(760);
        stage.setMinHeight(480);
        loadIcons();
        Settings s = Settings.get();
        stage.setWidth(s.getDouble("window.width", 1180));
        stage.setHeight(s.getDouble("window.height", 760));
        double x = s.getDouble("window.x", Double.NaN);
        double y = s.getDouble("window.y", Double.NaN);
        if (!Double.isNaN(x) && !Double.isNaN(y)) {
            stage.setX(x);
            stage.setY(y);
        }

        // Tray/balloon clicks arrive on the AWT thread; the macOS card on the FX thread.
        notifier = new Notifier(this::showWindow, () -> Platform.runLater(() -> {
            saveGeometry();
            hideToTray();
        }), this::openFromNotification, this::quit);
        OneInstance.whenAsked(this::showWindow); // opened again while running: this window comes forward
        // The tray is built on AWT's thread: what depends on it waits until it exists.
        var _ = notifier.ready().thenAccept(tray -> Platform.runLater(() -> {
            Platform.setImplicitExit(!tray);
            DockIcon.setTrayAvailable(tray);
        }));
        javafx.beans.InvalidationListener shown = o -> notifier.setWindowShown(stage.isShowing() && !stage.isIconified());
        stage.showingProperty().addListener(shown);
        stage.iconifiedProperty().addListener(shown);
        watchFocus();
        // macOS "Salir" (⌘Q, app menu, Dock, logout) quits for real; closing the window only hides it in the tray.
        MacQuit.install(this::quit, () -> {
            if (TrayReopen.shouldShow(stage.isShowing(), System.currentTimeMillis() - hiddenAt)) showWindow();
        });

        I18n.onChange(() -> Platform.runLater(this::relocalize));

        scene = new Scene(new javafx.scene.layout.StackPane(), stage.getWidth(), stage.getHeight());
        Theme.register(scene);
        stage.setScene(scene);
        window = new AwayRelease(stage, scene);
        // Without a Dock icon there's no app menu either, and ⌘Q lives in that menu.
        if (MainView.MAC) scene.getAccelerators().put(new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.Q,
                javafx.scene.input.KeyCombination.SHORTCUT_DOWN), this::quit);
        stage.setOnCloseRequest(e -> {
            saveGeometry();
            if (toTray()) {
                e.consume();
                hideToTray();
            } else {
                quit();
            }
        });

        // Ending any other way than quit() (logging out of the computer, kill): what was chosen last still reaches the disk.
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            ChatService svc = service;
            if (svc != null) svc.stop();
            Settings.get().flush(); // last: stopping may still change a setting
        }, "preferences-shutdown"));
        LogFiles.scheduleCleanup();
        if (s.localServer()) startLocalServer();
        String backend = s.backend();
        ChatService restored = switch (backend == null ? "" : backend) {
            case "demo" -> demoService();
            case "matrix" -> MatrixLogin.fromSettings();
            default -> null;
        };
        if (restored != null) showMain(restored);
        else showLogin();
        if (System.getProperty("unichat.snapshot") != null) {
            // Diagnostics run: invisible and behind other windows so it never takes the user's keyboard.
            stage.setOpacity(0);
            stage.setX(-10000);
        }
        showStage();
    }

    /** The window shown, then what follows it: the login asked for, the snapshot, the update check, the passkey probe. */
    private void showStage() {
        // A menu bar app isn't made active by opening: the window would open behind the others. Diagnostics never take focus.
        if (System.getProperty("unichat.snapshot") == null) DockIcon.show();
        stage.show();
        followSeen();
        if (System.getProperty("unichat.snapshot") != null) stage.toBack();
        // -Dunichat.startLogin=<protocol id>: open Ajustes > Cuentas with that network's login wizard.
        String startLogin = System.getProperty("unichat.startLogin");
        if (startLogin != null && window.view() != null) {
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
            wait.setOnFinished(e -> {
                MainView view = window.view();
                Network n = Network.fromProtocolId(startLogin); // an unknown id opens no login
                if (view != null && n != null) view.addAccount(n);
            });
            wait.play();
        }
        String snapshot = System.getProperty("unichat.snapshot");
        if (snapshot != null) new SnapshotRun(window.view(), scene, this::quit).start(snapshot);
        else UpdateChecker.get().start(); // diagnostics never ask GitHub
        // The passkey probe, only when asked for (-Dunichat.passkeyProbe=true or --passkey-probe), never in a snapshot.
        if (snapshot == null) { var _ = app.unichat.cloud.PasskeyProbe.onStart(uri -> Browser.open(uri.toString())); }
    }

    /** The demo keeps its choices and folders in the same files as the real service. */
    private static MockChatService demoService() {
        return app.unichat.service.DemoOlderChats.of(new PreferencesFile(
                Settings.dataDir().resolve("preferences.json"), Settings.dataDir().resolve("server-seen.json")));
    }

    private void showLogin() {
        SessionAlerts a = alerts;
        if (a != null) a.stop();
        alerts = null;
        window.clear();
        scene.setRoot(new LoginView(new SignInFlow(), this::showMain, () -> {
            Settings.get().setBackend("demo");
            showMain(demoService());
        }, Browser::open));
        Theme.applyAll();
    }

    /**
     * Installs whatever is missing and starts the local server in the background; the chat list shows from cache
     * meanwhile and the sync connects as soon as the server answers.
     */
    private void startLocalServer() {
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

    /** Adding a network on the local server installs and starts its bridge first. */
    private static BridgeProvisioner provisioner(LocalServer local) {
        return new BridgeProvisioner() {
            @Override public void ensure(Network n) throws Exception {
                local.ensureBridge(n.protocolId(), n.displayName(), msg -> { });
            }

            @Override public boolean provides(Network n) {
                return local.provides(n.protocolId());
            }

            @Override public @Nullable String provisioningUrl(Network n) {
                return local.provisioningUrl(n.protocolId());
            }

            @Override public BridgeStates states() {
                return local.states();
            }

            @Override public void loggedOut(Network n) {
                local.loggedOut(n.protocolId());
            }

            @Override public void reconfigure(Network n, java.util.function.Consumer<String> progress) throws Exception {
                local.reconfigureBridge(n.protocolId(), n.displayName(), progress);
            }

            @Override public void rewrite(Network n) throws Exception {
                local.rewriteBridgeConfig(n.protocolId());
            }
        };
    }

    private void showMain(ChatService svc) {
        if (Settings.get().localServer()) {
            LocalServer local = LocalServer.get();
            if (local != null) MatrixChatService.setBridgeProvisioner(provisioner(local));
        }
        service = svc;
        // Chats that save what they receive do it from the first sync, window shown or not; the menu-bar icon shows it.
        app.unichat.autosave.AutoSave.of(svc).setProgress(new app.unichat.autosave.AutoSave.Progress() {
            @Override public void changed(int done, int total) { notifier.setDownloadProgress(done, total); }
            @Override public void finished(int saved, app.unichat.model.Chat chat) {
                notifier.downloadsDone(saved, chat);
                if (cloud != null) { var _ = cloud.syncNow(); } // what was just saved goes up now, not at the next round
            }
            @Override public void failed(String what, app.unichat.model.Chat chat, @Nullable String messageId, String why) {
                notifier.downloadFailed(what, chat, messageId, why);
            }
        });
        // Never in the demo (its made-up chats would reach the person's account), but for a snapshot of Ajustes → Nube.
        if (!(svc instanceof MockChatService) || System.getProperty("unichat.snapshot") != null) {
            cloud = app.unichat.cloud.Cloud.create(Settings.dataDir(), svc::preferencesJson, svc::adoptPreferences,
                    () -> Platform.runLater(window::settingsSynced),
                    () -> app.unichat.autosave.AutoSave.of(svc).folders(),
                    new app.unichat.cloud.CloudInputs.Texts(app.unichat.autosave.AutoSave.textsDir(), app.unichat.autosave.AutoSave::isTextCopy,
                            app.unichat.autosave.AutoSave.of(svc)::textsArrived),
                    new app.unichat.cloud.CloudInputs.Personal(app.unichat.service.PinnedMessages.get()::json,
                            app.unichat.service.PinnedMessages.get()::adopt, Settings.get().dir().resolve("transcripts"), () -> signedHere(svc),
                            UnichatApp::sharedSessions, signInFrom(svc, new SignInTold(this::toast, notifier::sharedSignIn))));
            app.unichat.cloud.Cloud c = cloud;
            // What a chat says goes up as soon as it's kept, and looking at a deleted message asks the other computers first.
            app.unichat.autosave.AutoSave.of(svc).setTextSync(() -> { var _ = c.textsNow(); }, c::textsNow);
            // What it's doing: on the tray (its menu's lines and ring) and on the settings gear.
            c.addListener(new app.unichat.ui.CloudShown(c::status, notifier::setCloud, java.awt.EventQueue::invokeLater,
                    window::cloudChanged, Platform::runLater));
            cloud.start(java.time.Duration.ofMinutes(1));
        }
        window.start(() -> {
            MainView view = new MainView(svc, stage, notifier, this::logout, Browser::open);
            view.useCloud(cloud);
            return view;
        });
        SessionAlerts a = new SessionAlerts(svc, stage, notifier, window::currentChatId, this::logout);
        alerts = a;
        a.start();
        svc.start();
        webFront = WebFront.openIfAsked(svc, Browser::open);
    }

    /**
     * Rebuilds the window in the language just chosen: the same chat stays open, and the settings window, where the
     * change was made, reopens on the same page. Texts already built (open viewers, the demo's chats) keep the old one.
     * A view let go is built in the new language on opening.
     */
    private void relocalize() {
        notifier.relabel();
        if (window.view() == null || service == null) return;
        String page = SettingsWindow.currentPage();
        Stage settings = SettingsWindow.current();
        if (settings != null) settings.close();
        MainView view = window.rebuild();
        if (view != null && page != null) {
            view.showSettings();
            SettingsWindow.select(page);
        }
    }

    private void logout() {
        ChatService svc = service;
        service = null;
        if (svc == null) return;
        if (cloud != null) cloud.stop();
        cloud = null;
        if (webFront != null) webFront.close();
        webFront = null;
        // Off the UI thread: what's waiting goes first (seconds at most), then the session ends.
        var _ = java.util.concurrent.CompletableFuture.runAsync(() -> sendWhatsWaiting(svc)).thenCompose(v -> svc.logout()).whenComplete((v, err) -> Platform.runLater(() -> {
            svc.stop();
            Settings.get().clearSession();
            if (Settings.get().localServer()) {
                Settings.get().setLocalServer(false);
                MatrixChatService.setBridgeProvisioner(null);
                LocalServer local = LocalServer.get();
                if (local != null) Thread.ofVirtual().start(local::stop);
            }
            showLogin();
        }));
    }

    private long hiddenAt;

    private void loadIcons() {
        for (String size : new String[]{"16", "32", "64", "128", "256"}) {
            try (InputStream in = UnichatApp.class.getResourceAsStream("/app/unichat/icons/app-" + size + ".png")) {
                if (in != null) stage.getIcons().add(new Image(in));
            } catch (Exception ignored) {
                // Icons are optional.
            }
        }
    }

    /**
     * From the window shown on: whether anyone can see Unichat. {@code Seen} starts true, as Unichat always starts with
     * its window shown (never in the tray), so nothing that listens before this hears a change. A snapshot is seen,
     * whatever its windows do.
     */
    private void followSeen() {
        if (System.getProperty("unichat.snapshot") != null) {
            Seen.reset(true);
            return;
        }
        app.unichat.ui.desktop.AppWindows.watchShown(Seen.get()::windows);
        screenAway(Os.mac(), Os.windows()).start(Seen.get()::screenAway);
    }

    /**
     * Who says the screen is locked or asleep: the menu-bar helper on macOS, a message-only window on Windows, nobody
     * where there's no way to know.
     */
    static ScreenAway screenAway(boolean mac, boolean windows) {
        if (mac) return new MacScreen();
        if (windows) return new WindowsScreen();
        return ScreenAway.none();
    }

    private boolean toTray() {
        return notifier.hasTray() && Settings.get().minimizeToTray();
    }

    private void hideToTray() {
        hiddenAt = System.currentTimeMillis();
        stage.hide();
        DockIcon.hide();
    }

    /**
     * Tells the menu-bar icon whether any Unichat window has the focus (the settings or a photo count too). Each window
     * is watched while it's on screen: hidden ones leave {@code Window.getWindows()}, and come back when shown.
     */
    private void watchFocus() {
        app.unichat.ui.desktop.AppWindows.install(stage);
        javafx.beans.value.ChangeListener<Boolean> focus = (o, a, b) -> Platform.runLater(() ->
                notifier.setWindowFocused(javafx.stage.Window.getWindows().stream().anyMatch(javafx.stage.Window::isFocused)));
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) w.focusedProperty().addListener(focus);
        javafx.stage.Window.getWindows().addListener((javafx.collections.ListChangeListener<javafx.stage.Window>) c -> {
            while (c.next()) {
                for (javafx.stage.Window w : c.getRemoved()) w.focusedProperty().removeListener(focus);
                for (javafx.stage.Window w : c.getAddedSubList()) w.focusedProperty().addListener(focus);
            }
        });
    }

    /** A notification's click: the window, then its chat; the log says what it led to (after the open's own runLaters). */
    private void openFromNotification(String target) {
        showWindow();
        window.openNotified(target); // after the showing: a view let go is built again first
    }

    private void showWindow() {
        Platform.runLater(() -> {
            DockIcon.show();
            stage.show();
            stage.setIconified(false);
            stage.toFront();
            stage.requestFocus();
        });
    }

    private void saveGeometry() {
        Settings s = Settings.get();
        if (stage.isIconified() || stage.isMaximized()) return;
        s.setWindowGeometry(stage.getWidth(), stage.getHeight(), stage.getX(), stage.getY());
    }

    /**
     * What's waiting to be corrected before it goes is sent now, as written, before the service stops: quitting or
     * logging out never loses a message. At most a few seconds (a network that never answers mustn't hold quitting).
     */
    static void sendWhatsWaiting(ChatService svc) {
        try {
            app.unichat.ui.timeline.SendQueue.of(svc).drain().get(10, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception e) {
            System.err.println("Sending what was waiting: " + e);
        }
    }

    /** The window goes at once; what has to stop stops off the UI thread (it can take seconds per bridge), then the app ends. */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "quitting the app (as its NOPMD says)")
    private void quit() {
        Platform.runLater(() -> {
            if (stage.isShowing()) saveGeometry();
            stage.hide();
            notifier.dispose();
            app.unichat.cloud.Cloud c = cloud;
            ChatService s = service;
            LocalServer local = Settings.get().localServer() ? LocalServer.get() : null;
            java.util.List<Runnable> stops = new java.util.ArrayList<>();
            if (c != null) stops.add(c::stop);
            if (s != null) stops.add(() -> sendWhatsWaiting(s)); // before the service stops: it sends them
            if (s != null) stops.add(s::stop);
            if (local != null) stops.add(local::stop);
            // Exit off the FX thread: System.exit on it can deadlock with AWT's shutdown on macOS.
            var _ = Shutdown.stopThenEnd(stops, () -> {
                Platform.exit();
                System.exit(0); // NOPMD: DoNotTerminateVM, quitting the app
            });
        });
    }

    /** What the vault carries, handed to a service that signs in through bridges (the demo has none); each end told. */
    static java.util.function.Consumer<java.util.List<app.unichat.support.SharedSession>> signInFrom(ChatService svc,
            java.util.function.Consumer<app.unichat.service.SignInOutcome> ended) {
        return sessions -> {
            if (!(svc instanceof app.unichat.service.BridgeAccess b)) return;
            b.sharedSignIn().carried(sessions.stream().map(app.unichat.support.SharedSession::key).collect(java.util.stream.Collectors.toSet()));
            // One by one, so each is told as it ends (the service signs them in one at a time, in this order).
            for (app.unichat.support.SharedSession s : sessions) {
                var _ = b.signInShared(java.util.List.of(s)).thenAccept(outcomes -> outcomes.forEach(ended));
            }
        };
    }

    /** A line in the window's toast, when there's a view to show it. Any thread. */
    private void toast(String line) {
        Platform.runLater(() -> {
            MainView v = window.view();
            if (v != null) v.toast(line);
        });
    }

    /**
     * Each cookie/token bridge's logins on this computer's own server, for the vault's sessions; none without one (a
     * bridge left out is never read as signed out).
     */
    private static java.util.Map<String, java.util.List<app.unichat.support.SharedSession>> sharedSessions() {
        LocalServer local = Settings.get().localServer() ? LocalServer.get() : null;
        return local == null ? java.util.Map.of() : local.sharedSessions();
    }

    /** What is signed in on this computer, for its file in the vault: each account's network, its name here, and whether it works. */
    private static java.util.List<app.unichat.api.Computer.Signed> signedHere(ChatService svc) {
        return svc.accounts().stream().map(a -> new app.unichat.api.Computer.Signed(a.network().protocolId(),
                app.unichat.ui.chats.Accounts.name(a), a.status() == app.unichat.model.AccountStatus.CONNECTED)).toList();
    }
}
