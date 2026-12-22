package app.unichat;

import app.unichat.service.ChatService;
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
    /** The line it says on its console once it serves (never the token). */
    static final String READY = "Unichat core ready at ";

    private CoreMain() {}

    static boolean asked(String[] args) { return Arrays.asList(args).contains(ARGUMENT); }

    /** Runs the core until the process is ended, telling {@code console} when it serves. */
    static int run(PrintStream console) throws IOException, InterruptedException {
        CoreLink.forget(Settings.dataDir()); // left by a core that died: this one holds the folder now
        CoreWiring.useTheRealCore();
        var _ = followLanguage(Settings.get()); // what the core says (toasts, notices) in the language chosen, as it changes
        Running core = new Running(SessionCore.restore()); // NOPMD: CloseResource, served until the process ends (its end closes it)
        Path dir = Settings.dataDir();
        CoreLink.write(dir, core.server());
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            CoreLink.forget(dir); // first: no window finds a core that's going
            core.close();
            app.unichat.server.LocalServer local = Settings.get().localServer() ? app.unichat.server.LocalServer.get() : null;
            if (local != null) local.stop();
            Settings.get().flush();
        }, "core-end"));
        console.println(READY + core.server().address());
        if (WebFront.asked()) {
            WebFront.open(core.server(), app.unichat.ui.Browser::open);
            OneInstance claim = OneInstance.current(); // NOPMD: CloseResource, this run's claim, held until it ends
            if (claim != null) WebFront.openEachTimeAsked(claim, core.server(), app.unichat.ui.Browser::open);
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
        private final app.unichat.api.SystemNotices system;
        private @org.jspecify.annotations.Nullable SessionCore session;
        private app.unichat.service.@org.jspecify.annotations.Nullable Notices notices;

        Running(@org.jspecify.annotations.Nullable ChatService restored) throws IOException {
            this(restored, app.unichat.api.SystemNotices.NONE);
        }

        /** {@code system}: the computer's side of what the session tells, with or without a window. */
        Running(@org.jspecify.annotations.Nullable ChatService restored, app.unichat.api.SystemNotices system) throws IOException {
            this.system = system;
            welcome = new CoreWelcome(this::signedIn);
            server = WireServer.start(CoreRoles.always(welcome, welcome::forWindow));
            server.onGone(app.unichat.service.WindowStates.shared()::gone); // a window killed has no focus nor notices left
            WebFront.serve(server); // the web window, whoever opens it
            if (restored != null) { var _ = welcome.began(restored); }
        }

        WireServer server() { return server; }

        private synchronized void signedIn(ChatService svc) {
            SessionCore s = SessionCore.start(svc);
            session = s;
            app.unichat.service.Notices n = new app.unichat.service.Notices(svc, app.unichat.service.WindowStates.shared(), system,
                    app.unichat.api.Core.preferences());
            notices = n;
            n.start(() -> { var _ = s.logout(); }); // revoked elsewhere: signed out here too
            // Signed out from a window: its roles go, and the core waits for the next sign-in.
            s.afterLogout(this::signedOut);
            for (java.util.Map.Entry<String, WireServer.Role> r : CoreRoles.window(svc, s).entrySet()) {
                if (CoreRoles.WELCOME.equals(r.getKey()) || CoreRoles.TEXTS.equals(r.getKey())) continue; // served always
                server.serve(r.getKey(), r.getValue());
                sessionRoles.add(r.getKey());
            }
        }

        private void signedOut() {
            synchronized (this) {
                session = null;
                app.unichat.service.Notices n = notices;
                notices = null;
                if (n != null) n.stop();
                for (String name : sessionRoles) server.withdraw(name);
                sessionRoles.clear();
            }
            welcome.ended();
        }

        @Override
        public void close() {
            server.close();
            SessionCore s;
            app.unichat.service.Notices n;
            synchronized (this) {
                s = session;
                session = null;
                n = notices;
                notices = null;
            }
            if (n != null) n.stop();
            if (s != null) s.stop();
        }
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
