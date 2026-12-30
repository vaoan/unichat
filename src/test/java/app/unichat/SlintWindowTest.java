package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The Slint window ({@code rust/slint-window}) against a real core: {@code --core} as a program of its own with the demo
 * signed in, found by the window's tests through its link as a window on this disk finds it ({@code core-link.json},
 * the folder's lock held). Those tests ({@code tests/core.rs}, ignored by a plain {@code cargo test}) run here with
 * {@code --ignored}. Only with {@code -Dunichat.slintWindow=true} (CI's {@code rust} job, on every system): cargo
 * builds Slint for minutes, which no other run should pay.
 */
class SlintWindowTest {
    static final String FLAG = "unichat.slintWindow";
    private static final Path RUST = Path.of("rust");
    private static final Pattern PASSED = Pattern.compile("test result: ok\\. (\\d+) passed; 0 failed");

    @TempDir Path dir;

    @Test
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, and cargo on the tests' own crate")
    void theSlintWindowsTestsPassAgainstARealCore() throws Exception {
        assumeTrue(Boolean.getBoolean(FLAG), "-D" + FLAG + "=true runs the Slint window against a core");
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n"); // the demo, signed in
        Process core = new ProcessBuilder(List.of(ThisJava.binary(), "-cp", System.getProperty("java.class.path"),
                "-Dunichat.dataDir=" + dir, "-Djava.awt.headless=true", "-Dapple.awt.UIElement=true",
                Launcher.class.getName(), CoreMain.ARGUMENT)).redirectErrorStream(true).start();
        try {
            assertNotNull(CoreProcessTest.ready(core), "the core says when it serves");
            drain(core.getInputStream()); // what it says after: read, so its output never fills and stops it
            ProcessBuilder cargo = new ProcessBuilder("cargo", "test", "--locked", "-p", "unichat-slint", "--test", "core",
                    "--", "--ignored").directory(RUST.toFile()).redirectErrorStream(true);
            cargo.environment().put("UNICHAT_TEST_DATA", dir.toAbsolutePath().toString());
            Process tests = cargo.start();
            String out = new String(tests.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertEquals(0, tests.waitFor(), out);
            Matcher passed = PASSED.matcher(out);
            assertTrue(passed.find(), out);
            assertEquals(ignored(), Integer.parseInt(passed.group(1)), "every test against a core ran: " + out);
        } finally {
            core.destroy();
            core.waitFor();
        }
    }

    /** How many of the window's tests need a core: each is ignored by a plain {@code cargo test}. */
    private static int ignored() throws IOException {
        String tests = Files.readString(RUST.resolve("slint-window/tests/core.rs"), StandardCharsets.UTF_8);
        return (int) Pattern.compile("#\\[ignore").matcher(tests).results().count();
    }

    private static void drain(InputStream said) {
        Thread reader = new Thread(() -> {
            try (said) {
                said.transferTo(System.out);
            } catch (IOException ended) {
                // the core ended
            }
        }, "core-output");
        reader.setDaemon(true);
        reader.start();
    }
}
