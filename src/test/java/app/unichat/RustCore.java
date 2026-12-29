package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * The Rust core ({@code rust/core}, {@code unichat-core}) in front of a Java core, for the over-the-wire suite: with
 * {@code -Dunichat.rustCore=<its binary>}, every window speaks to it, and it answers what it ported and forwards the
 * rest to the Java core. That suite passing through it is how a port is proved (the design's "Proving parity").
 */
final class RustCore implements AutoCloseable {
    static final String FLAG = "unichat.rustCore";

    private final Process process;
    private final URI address;

    private RustCore(Process process, URI address) {
        this.process = process;
        this.address = address;
    }

    /** The binary {@code -Dunichat.rustCore} names, or null when the suite runs with the Java core alone. */
    static @Nullable String binary() {
        String b = System.getProperty(FLAG, "");
        return b.isBlank() ? null : b;
    }

    /**
     * Starts {@code binary} forwarding to the Java core at {@code java}; it says where it listens on its first line,
     * before anything else (JUnit's limit is the only one on that wait, as on every wait of a test).
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the binary the person running the tests named, with this test's own core's address")
    static RustCore start(String binary, URI java) throws IOException {
        Process p = new ProcessBuilder(binary, "--forward-to", java.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String first;
        // Its first line is all it says: the output is closed after it.
        try (var out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            first = out.readLine();
        } catch (IOException e) {
            p.destroy();
            throw e;
        }
        if (first == null || !first.startsWith("listening http://127.0.0.1:")) {
            p.destroy();
            throw new IOException("the Rust core didn't say where it listens: " + first);
        }
        return new RustCore(p, URI.create(first.substring("listening ".length())));
    }

    /** Where windows speak to it. */
    URI address() {
        return address;
    }

    /** Ends it: closing its input is its own way to stop (the Rust tests' {@code the_core_ends_when_its_input_does}). */
    @Override
    public void close() {
        try {
            process.getOutputStream().close();
            process.waitFor();
        } catch (IOException e) {
            process.destroy();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
        }
    }
}
