package app.unichat;

import app.unichat.wire.RemoteCore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Unichat as two programs: the core alone ({@code --core}) and the window alone ({@code --window}, here a headless
 * snapshot), each its own process. The window draws the core's chats, and ending it leaves the core running.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TwoProgramsUiTest {
    @TempDir Path dir;

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    void theWindowAloneDrawsTheCoresChatsAndEndingItLeavesTheCoreRunning() throws Exception {
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n");
        Process core = new ProcessBuilder(java("-Djava.awt.headless=true", CoreMain.ARGUMENT)).redirectErrorStream(true).start();
        try {
            String line = CoreProcessTest.ready(core);
            assertNotNull(line, "the core serves");
            Path png = dir.resolve("window.png");
            var coreSays = CoreProcessTest.saying(core, " window went"); // read from now on, as the core writes
            Process window = new ProcessBuilder(java("-Dunichat.snapshot=" + png, "-Dunichat.openChat=!family:demo", CoreWindow.ARGUMENT))
                    .redirectErrorStream(true).redirectOutput(dir.resolve("window.log").toFile()).start();
            assertEquals(0, window.waitFor(), "the window drew and ended");
            assertTrue(Files.readString(dir.resolve("window.log")).contains("The window ends: " + app.unichat.api.WindowEnd.DONE.why() + "."),
                    "the window's program says why it ended");
            assertEquals("The Java window went: " + app.unichat.api.WindowEnd.DONE.why() + ".", coreSays.get(),
                    "and the core, told before the link closed, says it as the window goes");
            assertTrue(Files.size(png) > 0, "what it drew");
            assertTrue(Files.exists(dir.resolve("window").resolve("settings.properties")), "its own settings, beside the core's");
            assertTrue(core.isAlive(), "the core goes on without its window");
            try (RemoteCore remote = CoreWindow.connect(dir)) {
                assertFalse(remote.chat().chats().isEmpty(), "and still serves its chats");
            }
        } finally {
            core.destroy();
            core.waitFor();
        }
    }

    /**
     * The system ending the window's program (a signal, as shutting down or logging off sends it): its shutdown hook
     * says so, and tells the core, which says it as the window goes (Windows ends a process with no end of its own).
     */
    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    void theSystemEndingTheWindowIsSaidByItAndByTheCore() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeFalse(app.unichat.support.Os.windows(), "Windows ends a process with no end of its own");
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n");
        Process core = new ProcessBuilder(java("-Djava.awt.headless=true", CoreMain.ARGUMENT)).redirectErrorStream(true).start();
        Process window = null;
        try {
            assertNotNull(CoreProcessTest.ready(core), "the core serves");
            var coreSays = CoreProcessTest.saying(core, " window went");
            // A snapshot that waits: the window stays up until the signal. Its set-up, on a chat the session hasn't, says so
            // once the window is shown: by then its end is heard (the hook is set before the window shows).
            window = new ProcessBuilder(java("-Dunichat.snapshot=" + dir.resolve("never.png"), "-Dunichat.snapshotDelay=3600",
                    "-Dunichat.openChat=no-such-chat", CoreWindow.ARGUMENT)).redirectErrorStream(true).start();
            assertNotNull(CoreProcessTest.saying(window, "Snapshot: no chat no-such-chat").get(), "the window is up, its end heard");
            var windowSays = CoreProcessTest.saying(window, "The window ends");
            assertTrue(window.toHandle().destroy(), "the signal sent"); // the process's own destroy() closes its output too
            assertEquals("The window ends: " + app.unichat.api.WindowEnd.SYSTEM.why() + ".", windowSays.get());
            assertEquals("The Java window went: " + app.unichat.api.WindowEnd.SYSTEM.why() + ".", coreSays.get());
        } finally {
            if (window != null) {
                var _ = window.destroyForcibly();
                window.waitFor();
            }
            core.destroy();
            core.waitFor();
        }
    }

    /**
     * A window alone and a core with no session: the window's sign-in screen signs in through the core, and the core
     * then serves the session's chats (to this window, another one, or none).
     */
    @Test
    void aWindowAloneSignsInToACoreWithNoSession() throws Exception {
        try {
            java.util.concurrent.CountDownLatch up = new java.util.concurrent.CountDownLatch(1);
            javafx.application.Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException running) {
            // another UI test started the toolkit
        }
        javafx.application.Platform.setImplicitExit(false);
        try (CoreMain.Running core = new CoreMain.Running(null);
             app.unichat.wire.WireClient window = app.unichat.wire.WireClient.connect(core.server().address(), core.server().token())) {
            app.unichat.api.Welcome welcome = window.role(app.unichat.wire.CoreRoles.WELCOME, app.unichat.api.Welcome.class);
            java.util.concurrent.BlockingQueue<String> heard = new java.util.concurrent.LinkedBlockingQueue<>();
            welcome.onSignedIn(() -> heard.add("in")); // what UnichatApp listens to, to show the chats
            app.unichat.ui.login.LoginView login = app.unichat.ui.FxWait.fx(() -> {
                app.unichat.ui.login.LoginView v = new app.unichat.ui.login.LoginView(welcome, u -> { });
                javafx.stage.Stage st = new javafx.stage.Stage();
                st.setOpacity(0);
                st.setScene(new javafx.scene.Scene(v, 600, 700));
                st.show();
                return v;
            });
            app.unichat.ui.FxWait.onFx(() -> login.lookupAll(".button").stream().map(javafx.scene.control.Button.class::cast)
                    .filter(b -> app.unichat.support.I18n.t("login.tryDemo").equals(b.getText())).findFirst().orElseThrow().fire());
            assertEquals("in", heard.take());
            assertTrue(welcome.signedIn());
            assertFalse(window.role(app.unichat.wire.CoreRoles.CHAT, app.unichat.service.ChatService.class).chats().isEmpty());
            app.unichat.ui.FxWait.onFx(() -> login.getScene().getWindow().hide());
        } finally {
            app.unichat.settings.Settings.get().clearSession();
        }
    }

    /** A Unichat of its own: this JVM's java and class path, this test's data folder, and {@code args}. */
    private List<String> java(String... args) {
        List<String> line = new ArrayList<>(List.of(ThisJava.binary(),
                "-cp", System.getProperty("java.class.path"), "-Dunichat.dataDir=" + dir, "-Dapple.awt.UIElement=true"));
        List<String> all = List.of(args);
        line.addAll(all.stream().filter(a -> a.startsWith("-D")).toList());
        line.add(Launcher.class.getName());
        line.addAll(all.stream().filter(a -> !a.startsWith("-D")).toList());
        return line;
    }
}
