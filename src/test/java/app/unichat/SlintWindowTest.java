package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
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
    private static final Duration READY_DEADLINE = Duration.ofMinutes(2);
    private static final Duration CARGO_DEADLINE = Duration.ofMinutes(40);
    private static final Pattern PASSED = Pattern.compile("test result: ok\\. (\\d+) passed; 0 failed");

    @TempDir Path dir;

    @Test
    @Timeout(value = 45, unit = TimeUnit.MINUTES) // cargo may build Slint first; its own deadline below comes sooner
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "cargo on the tests' own crate, with the test's own folder")
    void theSlintWindowsTestsPassAgainstARealCore() throws Exception {
        assumeTrue(Boolean.getBoolean(FLAG), "-D" + FLAG + "=true runs the Slint window against a core");
        Files.writeString(dir.resolve("session.properties"), "session.backend=demo\n"); // the demo, signed in
        Process core = CoreProcessTest.core(dir);
        Process tests = null;
        try {
            java.util.concurrent.FutureTask<String> ready = new java.util.concurrent.FutureTask<>(() -> CoreProcessTest.ready(core));
            Thread.ofVirtual().start(ready);
            assertNotNull(ready.get(READY_DEADLINE.toSeconds(), TimeUnit.SECONDS), "the core says when it serves");
            drain(core.getInputStream(), System.out); // what it says after: read, so its output never fills and stops it
            ProcessBuilder cargo = new ProcessBuilder("cargo", "test", "--locked", "-p", "unichat-slint", "--test", "core",
                    "--", "--ignored").directory(RUST.toFile()).redirectErrorStream(true);
            cargo.environment().put("UNICHAT_TEST_DATA", dir.toAbsolutePath().toString());
            tests = cargo.start();
            ByteArrayOutputStream said = new ByteArrayOutputStream();
            Thread reading = drain(tests.getInputStream(), said);
            boolean ended = tests.waitFor(CARGO_DEADLINE.toMinutes(), TimeUnit.MINUTES);
            reading.join(Duration.ofSeconds(10));
            String out = said.toString(StandardCharsets.UTF_8);
            assertTrue(ended, "cargo ended within " + CARGO_DEADLINE + ": " + out);
            assertEquals(0, tests.exitValue(), out);
            Matcher passed = PASSED.matcher(out);
            assertTrue(passed.find(), out);
            assertEquals(ignored(), Integer.parseInt(passed.group(1)), "every test against a core ran: " + out);
        } finally {
            if (tests != null) end(tests);
            end(core);
        }
    }

    /** Ends {@code p} and whatever it started (cargo's test program, the core's own children), and waits for it. */
    private static void end(Process p) throws InterruptedException {
        p.descendants().forEach(ProcessHandle::destroy);
        p.destroy();
        if (!p.waitFor(30, TimeUnit.SECONDS)) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly().waitFor(30, TimeUnit.SECONDS);
        }
    }

    /** How many of the window's tests need a core: each is ignored by a plain {@code cargo test}. */
    private static int ignored() throws IOException {
        String tests = Files.readString(RUST.resolve("slint-window/tests/core.rs"), StandardCharsets.UTF_8);
        return (int) Pattern.compile("#\\[ignore").matcher(tests).results().count();
    }

    /** Copies what {@code said} says to {@code to} on a thread of its own, until it ends. */
    private static Thread drain(InputStream said, OutputStream to) {
        Thread reader = new Thread(() -> {
            try (said) {
                said.transferTo(to);
            } catch (IOException ended) {
                // the process ended
            }
        }, "process-output");
        reader.setDaemon(true);
        reader.start();
        return reader;
    }
}
