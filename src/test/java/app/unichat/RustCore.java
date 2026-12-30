package app.unichat;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The Rust core ({@code rust/core}, {@code unichat-core}) in front of a Java core, for the over-the-wire suite: with
 * {@code -Dunichat.rustCore=<its binary>}, every window speaks to it, and it answers what it ported and forwards the
 * rest to the Java core. That suite passing through it is how a port is proved (the design's "Proving parity"). When it
 * ends it says what it answered and forwarded ({@code --tally}): a method it ports that reached the Java core fails the
 * test that ended it ({@link #close}).
 */
final class RustCore implements AutoCloseable {
    static final String FLAG = "unichat.rustCore";
    /** The biggest call the Rust core reads to see what it calls ({@code route.rs}'s {@code READ_LIMIT}). */
    static final int READ_LIMIT = 64 * 1024;

    private final Process process;
    private final URI address;
    private final Path tally;
    /** What it wrote when it ended; none until then. */
    private volatile List<String> told = List.of();

    private RustCore(Process process, URI address, Path tally) {
        this.process = process;
        this.address = address;
        this.tally = tally;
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
        Path tally = Files.createTempFile("unichat-rust-tally", ".txt");
        Process p = new ProcessBuilder(binary, "--forward-to", java.toString(), "--tally", tally.toString())
                .redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String first;
        // Its first line is all it says: the output is closed after it.
        try (var out = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            first = out.readLine();
        } catch (IOException e) {
            p.destroy();
            Files.deleteIfExists(tally);
            throw e;
        }
        if (first == null || !first.startsWith("listening http://127.0.0.1:")) {
            p.destroy();
            Files.deleteIfExists(tally);
            throw new IOException("the Rust core didn't say where it listens: " + first);
        }
        return new RustCore(p, URI.create(first.substring("listening ".length())), tally);
    }

    /** Where windows speak to it. */
    URI address() {
        return address;
    }

    /**
     * Ends it: closing its input is its own way to stop (the Rust tests' {@code the_core_ends_when_its_input_does}).
     * Then its tally is read: a core that didn't end well or wrote no tally (killed, failed, an older binary), or a
     * method it ports that it forwarded to the Java core, is an {@link AssertionError}: no tally proves nothing.
     */
    @Override
    public void close() {
        int exit = -1;
        try {
            process.getOutputStream().close();
            exit = process.waitFor();
        } catch (IOException e) {
            process.destroy();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            process.destroy();
        }
        told = readTally();
        if (exit != 0) throw new AssertionError("the Rust core ended with " + exit + ", its tally: " + told);
        if (told.stream().noneMatch(l -> l.startsWith("ported "))) throw new AssertionError("the Rust core wrote no tally");
        List<String> reached = reachedJava(told);
        if (!reached.isEmpty()) throw new AssertionError("ported methods reached the Java core: " + reached + " in " + told);
    }

    /** What it wrote when it ended ({@code ported texts.text}, {@code answered texts.text 3}…); none before. */
    List<String> told() {
        return told;
    }

    private List<String> readTally() {
        try {
            List<String> lines = Files.exists(tally) ? Files.readAllLines(tally, StandardCharsets.UTF_8) : List.of();
            Files.deleteIfExists(tally);
            return lines;
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    /**
     * Each {@code forwarded} line of {@code tally} that names a method it says it ports. A {@code deferred} one is a
     * call it handed back on purpose (values the contract doesn't take, a refused token), for the Java core's own error.
     */
    static List<String> reachedJava(List<String> tally) {
        List<String> ported = new ArrayList<>();
        for (String l : tally) if (l.startsWith("ported ")) ported.add(l.substring("ported ".length()));
        List<String> reached = new ArrayList<>();
        for (String l : tally) {
            String[] w = l.split(" ");
            if (w.length == 3 && "forwarded".equals(w[0]) && ported.contains(w[1])) reached.add(l);
        }
        return reached;
    }
}
