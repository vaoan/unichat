package app.unichat;

import app.unichat.service.ChatService;
import app.unichat.service.Session;
import app.unichat.settings.Settings;
import app.unichat.support.I18n;
import app.unichat.wire.CoreLink;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireServer;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;

/**
 * Unichat's core as a program of its own, asked for with {@value #ARGUMENT}: no window, no JavaFX. It serves on this
 * computer only ({@code app.unichat.wire}) and leaves where in {@link CoreLink}'s file, the owner's only. With no
 * session saved it waits for a sign-in ({@link CoreWelcome}); signed in, it serves the session's roles; signed out, it
 * waits for the next. It ends with a signal (its end removes the link). A window started with {@code --window}, or the
 * web window, speaks to it; with none it is still the whole Unichat.
 */
final class CoreMain {
    static final String ARGUMENT = "--core";
    /** The app's launcher of the core, beside the window's ({@link CoreWindow#LAUNCHER}): its own JVM's options (packaging/core-launcher.properties). */
    static final String LAUNCHER = "UnichatCore";
    /** The line it says on its console once it serves (never the token). */
    static final String READY = "Unichat core ready at ";

    private CoreMain() {}

    static boolean asked(String[] args) { return Arrays.asList(args).contains(ARGUMENT); }

    /**
     * Runs the core until the process is ended, telling {@code console} when it serves; {@code openWindow}: started again
     * while its window was open ({@code Recovery}), it opens one, as that window ended with the core before.
     */
    static int run(PrintStream console, boolean openWindow) throws IOException, InterruptedException {
        CoreLink.forget(Settings.dataDir()); // left by a core that died: this one holds the folder now
        CoreWiring.useTheRealCore();
        var _ = followLanguage(Settings.get()); // what the core says (toasts, notices) in the language chosen, as it changes
        // The tray and the menu bar are the core's: they stay with no window, and open one when asked.
        java.util.concurrent.atomic.AtomicReference<app.unichat.api.WindowOpener> opens = new java.util.concurrent.atomic.AtomicReference<>(id -> { });
        // "Salir" in the tray: an open window finishes its own work first, then asks for the end itself.
        java.util.concurrent.atomic.AtomicReference<Runnable> quits = new java.util.concurrent.atomic.AtomicReference<>(CoreMain::quit);
        app.unichat.desk.Tray tray = new app.unichat.desk.Tray(() -> opens.get().open(null), id -> opens.get().open(id),
                () -> quits.get().run());
        tray.follow(app.unichat.service.WindowStates.shared()); // its left click: a window shown and focused opens the menu
        Running core = new Running(SessionCore.restore(), new Side(tray, tray::shown, CoreMain::quit, tray::bringWindowForward), CoreMain::startWindow); // NOPMD: CloseResource, served until the process ends (its end closes it)
        opens.set(core.opener());
        quits.set(() -> core.opener().quit(CoreMain::quit, CoreMain::quitLater));
        Path dir = Settings.dataDir();
        CoreLink.write(dir, core.server());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            CoreLink.forget(dir); // first: no window finds a core that's going
            app.unichat.service.WindowStates.shared().coreEnds(); // the windows its end lets go go because of it (the log)
            core.close();
            tray.dispose();
            app.unichat.server.LocalServer local = Settings.get().localServer() ? app.unichat.server.LocalServer.get() : null;
            if (local != null) local.stop();
            app.unichat.service.WindowStates.flushShared(); // every window's place and draft
            Settings.get().flush();
        }, "core-end"));
        followSeen(app.unichat.service.WindowStates.shared(),
                app.unichat.desk.Screens.away(app.unichat.support.Os.mac(), app.unichat.support.Os.windows()));
        console.println(READY + core.server().address());
        if (WebFront.asked()) {
            WebFront.open(core.server(), app.unichat.ui.Browser::open);
            OneInstance claim = OneInstance.current(); // NOPMD: CloseResource, this run's claim, held until it ends
            if (claim != null) WebFront.openEachTimeAsked(claim, core.server(), app.unichat.ui.Browser::open);
        } else {
            OneInstance.whenAsked(() -> core.opener().open(null)); // Unichat opened again: its window
            var _ = app.unichat.desk.Reopen.onMac(() -> core.opener().open(null)); // macOS: opened again reaches this program
            Recovery.windowOpenWhen(() -> core.server().listens(app.unichat.service.JavaWindowOpener.ID));
            if (openWindow) core.opener().open(null);
        }
        new CountDownLatch(1).await(); // until the process is ended
        return 0;
    }

    /**
     * The core serving: {@code welcome} and the texts always, and a session's roles while one runs (the one saved, or
     * the next signed in to), withdrawn when it signs out.
     */
    static final class Running implements AutoCloseable {
        private final WireServer server;
        private final CoreWelcome welcome;
        private final java.util.List<String> sessionRoles = new java.util.ArrayList<>();
        private final Side side;
        private @org.jspecify.annotations.Nullable CoreSession session;

        private final app.unichat.service.JavaWindowOpener opener;

        Running(@org.jspecify.annotations.Nullable ChatService restored) throws IOException {
            this(restored, app.unichat.api.SystemNotices.NONE);
        }

        Running(@org.jspecify.annotations.Nullable ChatService restored, app.unichat.api.SystemNotices system) throws IOException {
            this(restored, system, CoreMain::startWindow);
        }

        Running(@org.jspecify.annotations.Nullable ChatService restored, app.unichat.api.SystemNotices system,
                java.util.function.Supplier<java.util.function.@org.jspecify.annotations.Nullable BooleanSupplier> startWindow) throws IOException {
            this(restored, new Side(system, s -> new Session.Shown() { }, () -> { }), startWindow);
        }

        /**
         * {@code side}: the computer's side of what the session tells, with or without a window, and the whole
         * Unichat's end; {@code startWindow}: starts the Java window's program, giving whether it is still alive (null
         * when it couldn't start).
         */
        Running(@org.jspecify.annotations.Nullable ChatService restored, Side side,
                java.util.function.Supplier<java.util.function.@org.jspecify.annotations.Nullable BooleanSupplier> startWindow) throws IOException {
            this.side = side;
            welcome = new CoreWelcome(app.unichat.service.WindowStates.shared()::quitAskedBy, this::signedIn, side.quit());
            server = WireServer.start(CoreRoles.always(welcome, welcome::forWindow));
            app.unichat.service.WindowStates.shared().onThisDiskAre(server::onThisDisk); // only these name a folder by its path
            opener = new app.unichat.service.JavaWindowOpener(app.unichat.service.WindowStates.shared().of(app.unichat.service.JavaWindowOpener.ID),
                    app.unichat.service.WindowStates.shared().signals(), server::listens,
                    () -> OneInstance.held(Settings.dataDir().resolve(CoreWindow.FOLDER)), side.forward(), startWindow); // a window's program holds its folder
            WebFront.serve(server); // the web window, whoever opens it
            if (restored != null) { var _ = welcome.began(restored); }
        }

        WireServer server() { return server; }

        /** Opens the Java window: the one there, or a new one; and asks it to quit first. */
        app.unichat.service.JavaWindowOpener opener() { return opener; }

        private synchronized void signedIn(ChatService svc) {
            // Signed out from a window: its roles go, and the core waits for the next sign-in.
            CoreSession s = CoreSession.start(svc, side.notices(), side.shown(), this::signedOut);
            session = s;
            for (java.util.Map.Entry<String, WireServer.Role> r : CoreRoles.window(svc, s.session()).entrySet()) {
                if (CoreRoles.WELCOME.equals(r.getKey()) || CoreRoles.TEXTS.equals(r.getKey())) continue; // served always
                server.serve(r.getKey(), r.getValue());
                sessionRoles.add(r.getKey());
            }
        }

        private void signedOut() {
            synchronized (this) {
                CoreSession s = session;
                session = null;
                if (s != null) s.signedOut();
                for (String name : sessionRoles) server.withdraw(name);
                sessionRoles.clear();
            }
            welcome.ended();
        }

        @Override
        public void close() {
            app.unichat.service.WindowStates.shared().onThisDiskAre(null); // its server answers no more
            server.close();
            CoreSession s;
            synchronized (this) {
                s = session;
                session = null;
            }
            if (s != null) s.stop();
        }
    }

    /**
     * The computer's side of a core: where notices go with no window to show them ({@code notices}, the tray), what else
     * a session tells it ({@code shown}, made for each session: the downloads' ring and notices, the cloud's lines), how
     * the whole Unichat ends ({@code quit}, "Salir" in the tray or a window), and how its window, a program of its own, is
     * brought to the front ({@code forward}: on macOS the menu-bar helper hands it the turn).
     */
    record Side(app.unichat.api.SystemNotices notices, java.util.function.Function<Session, Session.Shown> shown, Runnable quit,
                Runnable forward) {
        /** A side with nothing to bring a window forward (tests). */
        Side(app.unichat.api.SystemNotices notices, java.util.function.Function<Session, Session.Shown> shown, Runnable quit) {
            this(notices, shown, quit, () -> { });
        }
    }

    /** "Salir" from the tray: the whole Unichat ends, off the thread that asked (the shutdown hook closes what's open). */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "DM_EXIT", justification = "quitting the core is ending its process")
    static void quit() {
        Thread end = new Thread(() -> System.exit(0), "core-quit"); // NOPMD: DoNotTerminateVM, quitting the core is ending its process
        end.start();
    }

    /** How long the tray's "Salir" waits for an open window to finish its work and ask for the end itself. */
    static final java.time.Duration WINDOW_PATIENCE = java.time.Duration.ofSeconds(30);

    /** The whole Unichat ends after {@link #WINDOW_PATIENCE} if the window asked to quit never asks for the end. */
    private static void quitLater(Runnable end) {
        Thread.ofVirtual().name("core-quit-fallback").start(() -> {
            try {
                Thread.sleep(WINDOW_PATIENCE); // the window's own work has its limits well within this
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            System.err.println("Quitting: the window didn't finish within " + WINDOW_PATIENCE.toSeconds() + " s; ending anyway.");
            end.run();
        });
    }

    /** Starts the Java window as a program of its own, this one's command with {@code --window}; null when it can't. */
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this same program's own command from ProcessHandle.info(), with --window, as a list: no shell")
    static java.util.function.@org.jspecify.annotations.Nullable BooleanSupplier startWindow() {
        java.util.List<String> self = app.unichat.support.SelfCommand.current();
        if (self.isEmpty()) {
            System.err.println("The window can't be started: the system doesn't say how this program was.");
            return null;
        }
        try {
            Process p = new ProcessBuilder(windowCommand(self))
                    .inheritIO().start();
            var _ = sayWhenEnded(p, line -> System.err.println(line)); // NOPMD: LambdaCanBeMethodReference, stderr as it is when said (the log), not now
            return p::isAlive;
        } catch (IOException e) {
            System.err.println("The window couldn't start: " + e);
            return null;
        }
    }

    /**
     * Says in the core's log how the window's program {@code p} ended (its exit code: 0 when it ended as asked; a crash
     * has its own), to {@code log}, once it has; done when said. The window's reason ({@code WindowEnds}) comes with its
     * link; this is what's left to say when it died without one.
     */
    static java.util.concurrent.CompletableFuture<Void> sayWhenEnded(Process p, java.util.function.Consumer<String> log) {
        return p.onExit().thenAccept(ended -> log.accept("The Java window's program ended with code " + exitCode(ended.exitValue()) + "."));
    }

    /**
     * An exit code as the log keeps it: small ones as they are, a system's (Windows' 0xC0000005 for a crash) in hex, in
     * halves of four, as the log hides any run of 7 digits or more.
     */
    static String exitCode(int code) {
        if (Math.abs((long) code) < 1_000_000) return Integer.toString(code);
        return String.format(java.util.Locale.ROOT, "0x%04X_%04X", code >>> 16, code & 0xFFFF);
    }

    /** The window's command from this program's: the app's window launcher (its own JVM's options) when there is one, with --window. */
    static java.util.List<String> windowCommand(java.util.List<String> self) {
        return app.unichat.support.SelfCommand.otherProgram(self, CoreWindow.LAUNCHER, CoreWindow.ARGUMENT);
    }

    /**
     * Whether anyone can see Unichat ({@link app.unichat.support.Seen}), in the core alone: some window there that hasn't
     * said it's hidden ({@code windows}), and the screen here ({@code away}, its source started).
     */
    static void followSeen(app.unichat.service.WindowStates windows, app.unichat.support.ScreenAway away) {
        app.unichat.support.Seen seen = app.unichat.support.Seen.get();
        windows.addPresenceListener(p -> seen.windows(p.shown()));
        away.start(seen::screenAway);
    }

    /** Speaks the language {@code s} holds, now and whenever it changes (chosen in a window, alone or not): the listener. */
    static java.util.function.Consumer<@org.jspecify.annotations.Nullable String> followLanguage(Settings s) {
        I18n.use(s.language());
        java.util.function.Consumer<@org.jspecify.annotations.Nullable String> l = k -> {
            if (k == null || "ui.language".equals(k)) I18n.use(s.language());
        };
        s.addListener(l);
        return l;
    }
}
