package app.unichat;

import app.unichat.support.Os;
import app.unichat.wire.CoreLink;
import app.unichat.wire.RemoteCore;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The core as a program of its own: started with --core, it runs the session saved, and a window elsewhere speaks to it. */
class CoreProcessTest {
    @TempDir Path dir;

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    void theCoreRunsAsItsOwnProgramAndAWindowElsewhereSpeaksToIt() throws Exception {
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n"); // a session saved, as after signing in
        String java = Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
        Process core = new ProcessBuilder(List.of(java, "-cp", System.getProperty("java.class.path"), "-Dunichat.dataDir=" + dir,
                "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true", Launcher.class.getName(), CoreMain.ARGUMENT))
                .redirectErrorStream(true).start();
        try {
            String line = ready(core);
            assertNotNull(line, "it says when it serves");
            try (RemoteCore remote = CoreWindow.connect(dir)) {
                assertTrue(remote.chat().demo(), "the session saved: the demo");
                assertFalse(remote.chat().chats().isEmpty(), "its chats, from the other process");
            }
        } finally {
            core.destroy();
            core.waitFor();
        }
        // Ended by a signal it runs its end (Windows ends a process with no end of its own).
        if (!Os.windows()) assertFalse(Files.exists(dir.resolve(CoreLink.FILE)), "its link goes with it");
    }

    /** Signing out from a window leaves the core up, waiting for the next sign-in: it is the whole Unichat, window or not. */
    @Test
    void signingOutFromTheWindowLeavesTheCoreWaiting() throws Exception {
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n");
        Process core = core();
        try {
            assertNotNull(ready(core), "it says when it serves");
            try (RemoteCore remote = CoreWindow.connect(dir)) {
                remote.session().logout().get();
            }
            try (RemoteCore again = CoreWindow.connect(dir)) {
                assertFalse(again.welcome().signedIn(), "up, and signed out");
            }
            assertTrue(core.isAlive());
        } finally {
            core.destroy();
            core.waitFor();
        }
    }

    /** With nothing saved it starts all the same, says it's ready, and waits for a sign-in. */
    @Test
    void theCoreAloneStartsWithNoSessionAndSaysItIsReady() throws Exception {
        Process core = core();
        try {
            assertNotNull(ready(core), "ready with no session");
            try (RemoteCore remote = CoreWindow.connect(dir)) {
                assertFalse(remote.welcome().signedIn());
                assertTrue(remote.welcome().demo().get().signedIn());
            }
        } finally {
            core.destroy();
            core.waitFor();
        }
    }

    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    private Process core() throws java.io.IOException {
        String java = Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
        return new ProcessBuilder(List.of(java, "-cp", System.getProperty("java.class.path"), "-Dunichat.dataDir=" + dir,
                "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true", Launcher.class.getName(), CoreMain.ARGUMENT))
                .redirectErrorStream(true).start();
    }

    /** What the core says until it serves: its ready line, or null if it ended first. */
    static @org.jspecify.annotations.Nullable String ready(Process core) throws java.io.IOException {
        BufferedReader said = core.inputReader(); // NOPMD: CloseResource, the process's own output, closed with it
        String line = said.readLine();
        while (line != null && !line.startsWith(CoreMain.READY)) line = said.readLine();
        return line;
    }
}
