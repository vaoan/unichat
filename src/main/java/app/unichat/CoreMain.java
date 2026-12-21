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
 * Unichat's core as a program of its own, asked for with {@value #ARGUMENT}: no window, no JavaFX. It runs the session
 * saved (signed in before with the window), serves it on this computer only ({@code app.unichat.wire}) and leaves where
 * in {@link CoreLink}'s file, the owner's only. A window started with {@code --window} speaks to it. It ends with a
 * signal (its end removes the link); signing in is still the window's, in one program.
 */
final class CoreMain {
    static final String ARGUMENT = "--core";
    /** The line it says on its console once it serves (never the token). */
    static final String READY = "Unichat core ready at ";
    /** Ended at once: no session saved to run. */
    static final int NO_SESSION = 2;

    private CoreMain() {}

    static boolean asked(String[] args) { return Arrays.asList(args).contains(ARGUMENT); }

    /**
     * Runs the core until the process is ended, telling {@code console} when it serves; {@link #NO_SESSION} at once
     * without one.
     */
    static int run(PrintStream console) throws IOException, InterruptedException {
        CoreLink.forget(Settings.dataDir()); // left by a core that died: this one holds the folder now
        CoreWiring.useTheRealCore();
        var _ = followLanguage(Settings.get()); // what the core says (toasts, notices) in the language chosen, as it changes
        ChatService svc = SessionCore.restore();
        if (svc == null) {
            console.println("No session to run: sign in with Unichat's window first.");
            return NO_SESSION;
        }
        SessionCore session = SessionCore.start(svc);
        // Signed out from a window: a core with no session ends (its end, on another thread: the call that asked returns).
        session.afterLogout(CoreMain::endSignedOut);
        WireServer server = WireServer.start(CoreRoles.full(svc, session)); // NOPMD: CloseResource, served until the process ends (its end closes it)
        Path dir = Settings.dataDir();
        CoreLink.write(dir, server);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            CoreLink.forget(dir); // first: no window finds a core that's going
            server.close();
            session.stop();
            app.unichat.server.LocalServer local = Settings.get().localServer() ? app.unichat.server.LocalServer.get() : null;
            if (local != null) local.stop();
            Settings.get().flush();
        }, "core-end"));
        console.println(READY + server.address());
        new CountDownLatch(1).await(); // until the process is ended
        return 0;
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

        /** Signed out: the core alone ends, on a thread of its own so the call that signed out gets its answer first. */
    private static void endSignedOut() {
        Thread.ofPlatform().name("core-signed-out").start(CoreMain::exit);
    }

    private static void exit() {
        System.exit(0); // NOPMD: DoNotTerminateVM, the core alone ends with its session
    }
}
