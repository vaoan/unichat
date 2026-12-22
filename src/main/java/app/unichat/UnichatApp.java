package app.unichat;

import app.unichat.model.Network;
import app.unichat.server.LocalServer;
import app.unichat.server.LogFiles;
import app.unichat.api.CloudSync;
import app.unichat.service.ChatService;
import app.unichat.wire.RemoteCore;
import app.unichat.service.Session;
import app.unichat.service.SignInOutcome;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import app.unichat.support.ScreenAway;
import app.unichat.support.Seen;
import app.unichat.ui.AwayRelease;
import app.unichat.ui.Browser;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.desk.MacScreen;
import app.unichat.ui.desktop.TrayReopen;
import app.unichat.desk.WindowsScreen;
import app.unichat.ui.login.LoginView;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.ui.desktop.MacQuit;
import app.unichat.ui.MainView;
import app.unichat.ui.SessionAlerts;
import app.unichat.desk.Tray;
import app.unichat.ui.Theme;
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
    private Tray notifier;
    /** The session's service; null on the login screen and after logging out. */
    private volatile @Nullable ChatService service;
    /** The main window's view, let go while the window is closed a while and built again on opening. */
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private AwayRelease window;
    /** The session's notifications and unread count, with the window's view or without it; null on the login screen. */
    private @Nullable SessionAlerts alerts;
    /** The core running as its own program, when this is a window alone ({@code --window}); null: the core runs here. */
    private @Nullable RemoteCore remote;
    /** The session as the core runs it; null on the login screen. */
    private @Nullable Session session;
    /** Signing in when the core runs here: the one way, as a core alone signs in ({@link CoreMain}). */
    private final CoreWelcome ownWelcome = new CoreWelcome(svc -> {
        if (Platform.isFxApplicationThread()) showMain(svc);
        else Platform.runLater(() -> showMain(svc));
    });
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
        if (!speakToTheCoreElsewhere()) return;
        Recovery.watchUi(); // a window that stops answering starts Unichat again
        // A full disk stops messages with no other sign. Not for a snapshot: the screen it shows mustn't hang on this disk.
        if (System.getProperty("unichat.snapshot") == null) app.unichat.support.Storage.SHARED.watch(Settings.dataDir());
        Thread.ofVirtual().name("anim-sweep").start(app.unichat.codec.AnimDump::sweep); // what a restart mid-decode left
        // -Dunichat.language (tests, snapshots) wins over what was chosen in Ajustes.
        I18n.use(System.getProperty("unichat.language", app.unichat.api.Core.preferences().language())); // the core's, also from a window alone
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

        // Tray/balloon clicks arrive on the AWT thread, the helper's on its reader: each hops to FX itself.
        notifier = new Tray(this::showWindow, () -> Platform.runLater(() -> {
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
            if (svc != null && remote == null) svc.stop(); // a core elsewhere goes on
            app.unichat.ui.KeptPlace.flush(); // what the window told its place reaches the core, and its disk
            app.unichat.service.WindowStates.flushShared();
            Settings.get().flush(); // last: stopping may still change a setting
        }, "preferences-shutdown"));
        LogFiles.scheduleCleanup();
        RemoteCore r = remote; // NOPMD: CloseResource, the window's link to its core, closed when the window ends
        if (r != null) {
            // A core elsewhere signs in and out by itself (from this window, another one, or none): this one follows.
            r.welcome().onSignedIn(() -> Platform.runLater(() -> showMain(r.chat())));
            r.welcome().onSignedOut(() -> Platform.runLater(this::showLogin));
            if (r.welcome().signedIn()) showMain(r.chat());
            else showLogin();
        } else {
            ChatService restored = SessionCore.restore();
            if (restored != null) { var _ = ownWelcome.began(restored); } // shows the chats, on this thread
            else showLogin();
        }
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
        // The passkey probe, only when asked for (-Dunichat.passkeyProbe=true or --passkey-probe), never in a snapshot.
        if (snapshot == null) { var _ = app.unichat.cloud.PasskeyProbe.onStart(uri -> Browser.open(uri.toString())); }
    }

    private void showLogin() {
        SessionAlerts a = alerts;
        if (a != null) a.stop();
        alerts = null;
        window.clear();
        RemoteCore r = remote; // NOPMD: CloseResource, the window's link to its core, closed when the window ends
        scene.setRoot(new LoginView(r != null ? r.welcome() : ownWelcome, Browser::open));
        Theme.applyAll();
    }

    private void showMain(ChatService svc) {
        service = svc;
        Session core = remote != null ? remote.session() : SessionCore.start(svc); // a core elsewhere runs its session already
        session = core;
        CloudSync cloud = core.cloud();
        core.onShown(shown(cloud));
        // Where the window is lives in the core, under the Java window's name: a window built again, or started again, finds it.
        app.unichat.api.WindowState kept = remote != null ? remote.window()
                : app.unichat.service.WindowStates.shared().of(app.unichat.service.JavaWindowOpener.ID);
        window.start(() -> {
            MainView view = new MainView(svc, stage, notifier, kept, this::logout, Browser::open);
            view.useCloud(cloud);
            return view;
        });
        SessionAlerts a = new SessionAlerts(svc, stage, notifier, window::currentChatId, this::logout);
        alerts = a;
        a.start();
        if (remote == null) { // a window alone leaves it to its core (--core --web-front)
            java.util.Map<String, app.unichat.wire.WireServer.Role> roles =
                    new java.util.LinkedHashMap<>(app.unichat.wire.CoreRoles.always(ownWelcome, ownWelcome::forWindow));
            roles.putAll(app.unichat.wire.CoreRoles.window(svc, core));
            webFront = WebFront.openIfAsked(roles, Browser::open);
        }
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
        Session ending = session;
        service = null;
        session = null;
        if (svc == null || ending == null) return;
        if (webFront != null) webFront.close();
        webFront = null;
        // Off the UI thread: what's waiting goes first (seconds at most), then the session ends.
        var _ = java.util.concurrent.CompletableFuture.runAsync(() -> sendWhatsWaiting(svc)).thenCompose(v -> ending.logout())
                .whenComplete((v, err) -> Platform.runLater(() -> {
                    if (remote == null) ownWelcome.ended(); // a core elsewhere says so itself (onSignedOut)
                    showLogin();
                }));
    }

    /**
     * A window alone ({@code --window}) speaks to the core running elsewhere from here on; false when none answers, and
     * the window ends saying so.
     */
    private boolean speakToTheCoreElsewhere() {
        java.nio.file.Path coreDir = CoreWindow.coreDir();
        if (coreDir == null) return true;
        try {
            RemoteCore r = CoreWindow.connect(coreDir); // NOPMD: CloseResource, held in remote for as long as the window runs
            remote = r;
            r.onLost(() -> Platform.runLater(this::coreLost)); // after start(): the notifier is there by then
            return true;
        } catch (java.io.IOException e) {
            System.err.println("No core to speak to: " + e.getMessage() + ". Start it with --core.");
            Platform.exit();
            return false;
        }
    }

    /** The core went (killed, crashed): the window can do nothing without it, so it says so and closes. */
    private void coreLost() {
        System.err.println("The core this window spoke to stopped.");
        notifier.coreLost();
        quit();
    }

    /** What the session tells, shown: on the tray, the window and the settings gear. */
    private Session.Shown shown(@Nullable CloudSync cloud) {
        Runnable cloudShown = cloud == null ? () -> { } : new app.unichat.ui.CloudShown(cloud::status, notifier::setCloud,
                java.awt.EventQueue::invokeLater, window::cloudChanged, Platform::runLater);
        return new Session.Shown() {
            @Override public void downloads(int done, int total) { notifier.setDownloadProgress(done, total); }
            @Override public void downloadsDone(int saved, app.unichat.model.Chat chat) { notifier.downloadsDone(saved, chat); }
            @Override public void downloadFailed(String what, app.unichat.model.Chat chat, @Nullable String messageId, String why) {
                notifier.downloadFailed(what, chat, messageId, why);
            }
            @Override public void settingsSynced() { Platform.runLater(window::settingsSynced); }
            @Override public void cloudChanged() { cloudShown.run(); }
            @Override public void toast(String line) { UnichatApp.this.toast(line); }
            @Override public void signInNotice(String title, String body, SignInOutcome.State state) { notifier.sharedSignIn(title, body, state); }
        };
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
        return notifier.hasTray() && app.unichat.api.Core.preferences().minimizeToTray();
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
            Session c = session;
            ChatService s = service;
            boolean ownCore = remote == null; // a core elsewhere goes on when its window ends
            LocalServer local = ownCore && Settings.get().localServer() ? LocalServer.get() : null;
            java.util.List<Runnable> stops = new java.util.ArrayList<>();
            if (s != null) stops.add(() -> sendWhatsWaiting(s)); // before the service stops: it sends them
            if (c != null && ownCore) stops.add(c::stop);
            if (local != null) stops.add(local::stop);
            // Exit off the FX thread: System.exit on it can deadlock with AWT's shutdown on macOS.
            var _ = Shutdown.stopThenEnd(stops, () -> {
                Platform.exit();
                System.exit(0); // NOPMD: DoNotTerminateVM, quitting the app
            });
        });
    }

    /** A line in the window's toast, when there's a view to show it. Any thread. */
    private void toast(String line) {
        Platform.runLater(() -> {
            MainView v = window.view();
            if (v != null) v.toast(line);
        });
    }
}
