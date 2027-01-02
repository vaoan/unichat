package app.unichat;

import app.unichat.model.Network;
import app.unichat.server.LocalServer;
import app.unichat.server.LogFiles;
import app.unichat.service.ChatService;
import app.unichat.wire.RemoteCore;
import app.unichat.service.Session;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import app.unichat.support.Seen;
import app.unichat.ui.Browser;
import app.unichat.ui.desktop.DockBadge;
import app.unichat.ui.desktop.DockIcon;
import app.unichat.ui.login.LoginView;
import app.unichat.ui.settings.SettingsWindow;
import app.unichat.ui.desktop.MacQuit;
import app.unichat.ui.MainView;
import app.unichat.ui.WindowLife;
import app.unichat.api.WindowEnd;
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

/**
 * The Java window: chooses the sign-in screen or the chats and owns the window. Opened the plain way it is a program of
 * its own beside the core ({@code --window}), and closing it ends only it; in one program (snapshots, tests,
 * {@code -Dunichat.oneProgram=true}) the core runs here too, with its tray, and closing the window quits everything.
 */
public final class UnichatApp extends Application {
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Scene scene;
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private WindowLife life;
    @SuppressWarnings("NullAway.Init") // start() sets it first: JavaFX calls nothing of this class before start()
    private Ends ends;
    /** The core's tray, when the core runs in this program; null for a window alone (its core has its own). */
    private @Nullable Tray tray;
    /** The session's service; null on the login screen and after logging out. */
    private volatile @Nullable ChatService service;
    /** The chats' view; null on the login screen. */
    private volatile @Nullable MainView view;
    /** The core running as its own program, when this is a window alone ({@code --window}); null: the core runs here. */
    private @Nullable RemoteCore remote;
    /** The session as the core runs it; null on the login screen. */
    private @Nullable Session session;
    /** The session and its notices, when the core runs here; null otherwise and on the login screen. */
    private @Nullable CoreSession ownSession;
    /** Signing in when the core runs here: the one way, as a core alone signs in ({@link CoreMain}). */
    private final CoreWelcome ownWelcome = new CoreWelcome(w -> app.unichat.service.WindowStates.shared().quitAskedBy(w), svc -> { // the shared states as they are when a window quits
        if (Platform.isFxApplicationThread()) showMain(svc);
        else Platform.runLater(() -> showMain(svc));
    }, () -> ends.coreQuits().run()); // a window asked the core in this program to quit (the web's)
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

    /**
     * From now on, starting again ({@link Recovery}) ends {@code life} first: its reason said, then {@code windowsGo}, then
     * the core told (none left up that can't draw while the JVM ends).
     */
    static void endsWhenStartingAgain(WindowLife life, Runnable windowsGo) {
        Recovery.beforeEnding(() -> life.endsAnyway(WindowEnd.RESTART, windowsGo));
    }

    /** Every window hidden, waited for at most {@link #WINDOWS_GO_WITHIN}. */
    private static void hideAll() {
        try {
            if (!app.unichat.ui.desktop.EndingWindows.hideAll(WINDOWS_GO_WITHIN)) System.err.println("Recovery: the window didn't answer; ending with it up.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** How long starting again waits for the windows to go: an FX thread that stopped answering never holds it. */
    private static final java.time.Duration WINDOWS_GO_WITHIN = java.time.Duration.ofSeconds(5);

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
        placeWindow();

        RemoteCore r = remote; // NOPMD: CloseResource, the window's link to its core, closed when the window ends
        // Where the window is lives in the core, under the Java window's name: a window built again, or started again, finds it.
        app.unichat.api.WindowState kept = r != null ? r.window()
                : app.unichat.service.WindowStates.shared().of(app.unichat.service.JavaWindowOpener.ID);
        boolean snapshot = System.getProperty("unichat.snapshot") != null;
        // Diagnostics never take the person's keyboard: a snapshot's window is never made the active app.
        life = new WindowLife(stage, kept, () -> view, snapshot ? () -> { } : DockIcon::show);
        life.follow(DockBadge::show); // the core's title and count (its unread chats), and the core bringing this window forward
        endsWhenStartingAgain(life, UnichatApp::hideAll); // starting again, the windows go first: none left that can't draw
        if (r != null) {
            // A window alone: closing it, or its core going, ends this program; the core goes on as the whole Unichat.
            Platform.setImplicitExit(true);
            life.endOnClose(this::endWindow);
            life.endWhenLost(r::onLost);
            // "Salir" here or in the tray, or closing with "keep running in the tray" off: the window's work first, then the core.
            ends = Ends.twoPrograms(life, r.welcome()); // the core is asked off the FX thread, once the window's work is done
            life.quitWhenAsked(r.welcome(), () -> !app.unichat.api.Core.preferences().minimizeToTray(), ends.coreQuits());
        } else {
            // One program: the core's tray is here, and closing the window quits everything. Its clicks arrive on AWT's
            // thread (the helper's on its reader): each hops to FX.
            life.endOnClose(then -> quit()); // the core is this program: it ends with it (before the tray can ask for it)
            ends = Ends.oneProgram(life);
            tray = Tray.withTheWindowHere(target -> Platform.runLater(() -> life.bring(target)), ends.coreQuits());
            tray.follow(app.unichat.service.WindowStates.shared()); // the window tells its place there: focus, shown
        }
        Runnable quitting = ends.quit();
        Tray here = tray;
        OneInstance.whenAsked(openedAgain(here == null ? null : here::bringHere, target -> Platform.runLater(() -> life.bring(target))));
        var _ = app.unichat.ui.desktop.AppWindows.install(stage); // for the app's whole life
        // macOS "Salir" (⌘Q, app menu, Dock, logout) ends the whole Unichat: the core first.
        MacQuit.install(quitting);

        I18n.onChange(() -> Platform.runLater(this::relocalize));

        scene = new Scene(new javafx.scene.layout.StackPane(), stage.getWidth(), stage.getHeight());
        Theme.register(scene);
        stage.setScene(scene);
        // Without a Dock icon there's no app menu either, and ⌘Q lives in that menu.
        if (MainView.MAC) scene.getAccelerators().put(new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.Q,
                javafx.scene.input.KeyCombination.SHORTCUT_DOWN), quitting);

        // Ending any other way than quit() (logging out of the computer, kill): what was chosen last still reaches the disk.
        // Nothing said before it: the system is ending this program (said first, told to the core once all is written).
        // Set before the window shows: whatever it does once shown comes after (TwoProgramsUiTest relies on it).
        Runtime.getRuntime().addShutdownHook(new Thread(() -> life.endsAnyway(WindowEnd.SYSTEM, () -> {
            ChatService svc = service;
            if (svc != null && remote == null) svc.stop(); // a core elsewhere goes on
            app.unichat.ui.KeptPlace.flush(); // what the window told its place reaches the core, and its disk
            app.unichat.service.WindowStates.flushShared();
            Settings.get().flush(); // last: stopping may still change a setting
        }), "preferences-shutdown"));
        LogFiles.scheduleCleanup();
        if (r != null) {
            // A core elsewhere signs in and out by itself (from this window, another one, or none): this one follows.
            r.welcome().onSignedIn(() -> Platform.runLater(() -> showMain(r.chat())));
            r.welcome().onSignedOut(() -> Platform.runLater(this::showLogin));
            if (r.welcome().signedIn()) showMain(r.chat());
            else showLogin();
        } else {
            ownWelcome.onSignedOut(() -> Platform.runLater(this::showLogin)); // from this window, or revoked elsewhere
            ChatService restored = SessionCore.restore();
            if (restored != null) { var _ = ownWelcome.began(restored); } // shows the chats, on this thread
            else showLogin();
        }
        if (snapshot) {
            // Diagnostics run: invisible and behind other windows so it never takes the user's keyboard.
            stage.setOpacity(0);
            stage.setX(-10000);
        }
        showStage();
    }

    /** The window where it was last, at the size it had. */
    private void placeWindow() {
        Settings s = Settings.get();
        stage.setWidth(s.getDouble("window.width", 1180));
        stage.setHeight(s.getDouble("window.height", 760));
        double x = s.getDouble("window.x", Double.NaN);
        double y = s.getDouble("window.y", Double.NaN);
        if (!Double.isNaN(x) && !Double.isNaN(y)) {
            stage.setX(x);
            stage.setY(y);
        }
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
        if (startLogin != null && view != null) {
            javafx.animation.PauseTransition wait = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(3));
            wait.setOnFinished(e -> {
                MainView v = view;
                Network n = Network.fromProtocolId(startLogin); // an unknown id opens no login
                if (v != null && n != null) v.addAccount(n);
            });
            wait.play();
        }
        String snapshot = System.getProperty("unichat.snapshot");
        // A snapshot of a window alone ends only the window: its core goes on.
        if (snapshot != null) new SnapshotRun(view, this::hasChat, scene, ends.done(), snapshotCore(),
                SnapshotEnd.ofThisProgram()).start(snapshot);
        // The passkey probe, only when asked for (-Dunichat.passkeyProbe=true or --passkey-probe), never in a snapshot.
        if (snapshot == null) { var _ = app.unichat.cloud.PasskeyProbe.onStart(uri -> Browser.open(uri.toString())); }
    }

    /** The sign-in screen: signed out (here, from another window, or revoked elsewhere), or never signed in. FX thread. */
    private void showLogin() {
        service = null;
        session = null;
        ownSession = null;
        SettingsWindow.close(); // signed out from its profile page, or anywhere: it goes with the session
        dropView();
        RemoteCore r = remote; // NOPMD: CloseResource, the window's link to its core, closed when the window ends
        scene.setRoot(new LoginView(r != null ? r.welcome() : ownWelcome, Browser::open));
        Theme.applyAll();
    }

    /** The message boxes of the core in this process, for a snapshot's diagnostics; null when the core is elsewhere. */
    private app.unichat.service.@Nullable WindowViews snapshotCore() {
        ChatService svc = service;
        return remote == null && svc != null ? app.unichat.service.WindowViews.ofItsOwn(svc) : null;
    }

    private void showMain(ChatService svc) {
        service = svc;
        Session core;
        RemoteCore r = remote; // NOPMD: CloseResource, the window's link to its core, closed when the window ends
        if (r != null) {
            core = r.session(); // a core elsewhere runs its session already, with its notices
        } else {
            Tray t = java.util.Objects.requireNonNull(tray, "the core's tray, built with the window in one program");
            CoreSession own = CoreSession.start(svc, t, t::shown, () -> {
                CoreSession ending = ownSession;
                if (ending != null) ending.signedOut();
                ownWelcome.ended(); // the window follows (onSignedOut)
            });
            ownSession = own;
            core = own.session();
        }
        session = core;
        core.onShown(shown());
        dropView();
        putView(svc);
        if (r == null) { // a window alone leaves it to its core (--core --web-front)
            java.util.Map<String, app.unichat.wire.WireServer.Role> roles =
                    new java.util.LinkedHashMap<>(app.unichat.wire.CoreRoles.always(ownWelcome, ownWelcome::forWindow));
            roles.putAll(app.unichat.wire.CoreRoles.window(svc, core));
            webFront = WebFront.openIfAsked(roles, Browser::open);
        }
    }

    /** Whether the session running has chat {@code id}. */
    private boolean hasChat(String id) {
        ChatService svc = service;
        return svc != null && svc.chat(id) != null;
    }

    /** A new view of the chats, where the core keeps this window's place (the chat open, its scroll, the list). FX thread. */
    private MainView putView(ChatService svc) {
        app.unichat.api.WindowRoles roles = remote != null ? remote.windowRoles()
                : app.unichat.service.WindowViews.of(svc).heldRoles(app.unichat.service.JavaWindowOpener.ID);
        MainView v = new MainView(svc, stage, roles, this::logout, Browser::open);
        view = v;
        scene.setRoot(v);
        Theme.restyle(); // the core's look, as the view applied it
        return v;
    }

    /** The view gone (what it registered on the stage and the app's singletons too). FX thread. */
    private void dropView() {
        MainView old = view;
        view = null;
        if (old != null) old.dispose(); // waits until the core heard where it was: the next view opens there
    }

    /**
     * Rebuilds the window in the language just chosen: the same chat stays open (the place is the core's), and the
     * settings window, where the change was made, reopens on the same page. Texts already built (open viewers, the
     * demo's chats) keep the old one.
     */
    private void relocalize() {
        Tray t = tray;
        if (t != null) t.relabel();
        ChatService svc = service;
        Session s = session;
        if (view == null || svc == null || s == null) return;
        String page = SettingsWindow.currentPage();
        Stage settings = SettingsWindow.current();
        if (settings != null) settings.close();
        dropView();
        MainView v = putView(svc);
        if (page != null) {
            v.showSettings();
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
        // Off the UI thread: the core sends what's waiting first (seconds at most), then the session ends. The core says
        // it signed out (onSignedOut), and the window shows the sign-in.
        var _ = java.util.concurrent.CompletableFuture.completedFuture(null).thenComposeAsync(v -> ending.logout())
                .whenComplete((v, err) -> {
                    if (err != null) System.err.println("Signing out: " + err);
                });
    }

    /**
     * A window alone ({@code --window}) speaks to the core running elsewhere from here on; false when none answers, and
     * the window ends saying so.
     */
    private boolean speakToTheCoreElsewhere() {
        java.nio.file.Path coreDir = CoreWindow.coreDir();
        if (coreDir == null) return true;
        try {
            remote = CoreWindow.connect(coreDir); // held for as long as the window runs, closed when it ends
            return true;
        } catch (java.io.IOException e) {
            System.err.println("No core to speak to: " + e.getMessage() + ". Start it with --core.");
            Platform.exit();
            return false;
        }
    }

    /** What the session tells this window: the toast (the cloud on the gear and above a chat is the core's). */
    private Session.Shown shown() {
        return new Session.Shown() {
            @Override public void toast(String line) { UnichatApp.this.toast(line); }
        };
    }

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
     * its window shown, so nothing that listens before this hears a change. A snapshot is seen, whatever its windows do.
     */
    private void followSeen() {
        if (System.getProperty("unichat.snapshot") != null) {
            Seen.reset(true);
            return;
        }
        // A window alone tells its core too: the core alone knows whether anyone sees Unichat by its windows.
        app.unichat.ui.KeptPlace told = new app.unichat.ui.KeptPlace(life.kept());
        app.unichat.ui.desktop.AppWindows.watchShown(shown -> {
            Seen.get().windows(shown);
            told.shown(shown);
        });
        app.unichat.desk.Screens.away(Os.mac(), Os.windows()).start(Seen.get()::screenAway);
    }

    private void saveGeometry() {
        Settings s = Settings.get();
        if (stage.isIconified() || stage.isMaximized()) return;
        s.setWindowGeometry(stage.getWidth(), stage.getHeight(), stage.getX(), stage.getY());
    }

    /**
     * A window alone ends: the window goes at once; what's waiting is sent, what it told its place reaches the core,
     * then {@code then} runs (quitting: the core is asked to end everything), the link closes and this program ends
     * (off the UI thread). Closing only the window, the core goes on.
     */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "a window alone ends its own program (as its NOPMD says)")
    private void endWindow(Runnable then) {
        Platform.runLater(() -> {
            if (stage.isShowing()) saveGeometry();
            stage.hide();
            RemoteCore r = remote; // closed on the way out, below
            var _ = Shutdown.stopThenEnd(java.util.List.of(), () -> { // its place told to the core before the link closes
                then.run();
                if (r != null) r.close();
                Platform.exit();
                System.exit(0); // NOPMD: DoNotTerminateVM, a window alone ends its own program
            });
        });
    }

    /**
     * The whole Unichat in one program quits: the window goes at once; what has to stop stops off the UI thread (it can
     * take seconds per bridge), then the app ends.
     */
    @SuppressFBWarnings(value = "DM_EXIT", justification = "quitting the app (as its NOPMD says)")
    private void quit() {
        Platform.runLater(() -> {
            if (stage.isShowing()) saveGeometry();
            stage.hide();
            Tray t = tray;
            if (t != null) t.dispose();
            CoreSession c = ownSession;
            LocalServer local = remote == null && Settings.get().localServer() ? LocalServer.get() : null;
            java.util.List<Runnable> stops = new java.util.ArrayList<>();
            if (c != null) stops.add(c::stop);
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
            MainView v = view;
            if (v != null) v.toast(line);
        });
    }

    /**
     * How the window's program ends, each with the reason it says: {@code quit} the person's ("Salir", ⌘Q, the app
     * menu), {@code coreQuits} the core's (the tray's "Salir", another window's), {@code done} a snapshot's. A window
     * alone finishes its work and then asks its core to end; in one program the core is this program and ends with it.
     */
    record Ends(Runnable quit, Runnable coreQuits, Runnable done) {
        static Ends oneProgram(WindowLife life) {
            return new Ends(() -> life.end(WindowEnd.QUIT), () -> life.end(WindowEnd.CORE_QUIT), () -> life.end(WindowEnd.DONE));
        }

        static Ends twoPrograms(WindowLife life, app.unichat.api.Welcome core) {
            return new Ends(() -> life.quit(core, WindowEnd.QUIT), () -> life.quit(core, WindowEnd.CORE_QUIT), () -> life.end(WindowEnd.DONE));
        }
    }

    /**
     * Unichat opened again on this program's folder: with the core's tray here (one program) it brings the window as the
     * tray's click does, this program to the front too ({@code trayHere}, {@code Tray.bringHere}); a window alone just
     * comes ({@code bring}: its core brings it forward when the core is opened again).
     */
    static Runnable openedAgain(java.util.function.@Nullable Consumer<String> trayHere, java.util.function.Consumer<String> bring) {
        if (trayHere == null) return () -> bring.accept("");
        java.util.function.Consumer<String> here = trayHere;
        return () -> here.accept("");
    }

}
