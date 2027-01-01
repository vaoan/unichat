package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

/**
 * The one way Unichat runs a program: one that sticks can't hold Unichat past its time, a full output pipe can't stick
 * one, and one stopped (out of time, or its thread interrupted) is stopped with its children.
 */
public final class Processes {
    /** A child it leaves running can keep the pipe open forever: past this, what was read is all there is. */
    private static final long READER_GRACE_MS = 2_000;

    private Processes() {}

    /**
     * How it ended.
     * @param finished false: it ran out of time and was killed
     * @param exit its exit code; -1 when it didn't finish
     * @param out what it printed, if it was captured
     */
    public record Result(boolean finished, int exit, String out) {
        public boolean ok() { return finished && exit == 0; }
    }

    /**
     * How long a program may take: in all, and without printing anything (one quiet that long is stuck, when a long
     * job's whole time can't be told ahead). Seconds; {@link Long#MAX_VALUE}: no such limit.
     */
    public record Limit(long seconds, long silentSeconds) {
        public static Limit of(long seconds) { return new Limit(seconds, Long.MAX_VALUE); }

        public static Limit whileTalking(long silentSeconds) { return new Limit(Long.MAX_VALUE, silentSeconds); }
    }

    /**
     * Runs {@code cmd} with its output discarded.
     *
     * @param dir where it runs; null: wherever Unichat does
     */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the one place programs start: callers pass argument lists, never a shell, so each value is one argument whatever it holds; a file from other people reaches ffmpeg only through Ffmpeg.input (only that file, only Unichat's formats)")
    public static Result quiet(List<String> cmd, @Nullable Path dir, long seconds) throws IOException, InterruptedException {
        ProcessBuilder b = new ProcessBuilder(cmd).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD);
        if (dir != null) b.directory(dir.toFile());
        return capture(b, seconds);
    }

    /** Runs {@code cmd} and keeps its standard output; errors are left out, so they can't pass for the answer. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the one place programs start: callers pass argument lists, never a shell, so each value is one argument whatever it holds; a file from other people reaches ffmpeg only through Ffmpeg.input (only that file, only Unichat's formats)")
    public static Result capture(List<String> cmd, long seconds) throws IOException, InterruptedException {
        return capture(new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD), seconds);
    }

    /** The same for a command that needs its own folder or redirects. It always gets an empty standard input. */
    public static Result capture(ProcessBuilder command, long seconds) throws IOException, InterruptedException {
        return capture(command, seconds, null);
    }

    /** The same, handing {@code eachLine} every line of output as it comes (a download's progress); null: none. */
    public static Result capture(ProcessBuilder command, long seconds, @Nullable Consumer<String> eachLine)
            throws IOException, InterruptedException {
        return capture(command, Limit.of(seconds), null, eachLine);
    }

    /**
     * What all the others come to: {@code input} (null: none) is written to it while it runs, its output is read as it
     * comes, and past {@code limit} it's stopped with its children. Interrupting the waiting thread stops it the same
     * way, and this throws {@link InterruptedException}.
     */
    public static Result capture(ProcessBuilder command, Limit limit, @Nullable String input,
                                 @Nullable Consumer<String> eachLine) throws IOException, InterruptedException {
        Ran r = run(command, limit, input, eachLine);
        return new Result(r.finished(), r.exit(), r.out().toString(StandardCharsets.UTF_8));
    }

    /** Reads a program's output as it comes. */
    @FunctionalInterface
    public interface Reader {
        void read(InputStream out) throws IOException;
    }

    /**
     * Hands {@code reader} its output as it comes (a video's frames, one at a time: kept whole they were the peak that
     * filled the memory), within {@code seconds}. Stopped with its children past the limit, when the reader is done or
     * fails, or when this thread is interrupted. Whether it ended well.
     */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "Process.destroyForcibly kills the process; the Process it returns is the same one")
    public static boolean read(ProcessBuilder command, long seconds, Reader reader) throws IOException, InterruptedException {
        Process p = start(command);
        closeInput(p);
        java.util.concurrent.ScheduledFuture<?> limit = LIMITS.schedule(() -> {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        }, seconds, TimeUnit.SECONDS);
        try (InputStream out = p.getInputStream()) {
            reader.read(out);
            return p.waitFor(seconds, TimeUnit.SECONDS) && p.exitValue() == 0;
        } finally {
            limit.cancel(false);
            if (p.isAlive()) stop(p);
        }
    }

    /**
     * {@code command} started, unless this thread was interrupted: a video's copy cancelled (the person scrolled past,
     * the window closed) before its ffmpeg started still started it, killed at once but open on the video for a moment,
     * and on Windows that file couldn't be deleted (CI: a test's folder). The interrupt stays set for the caller.
     */
    private static Process start(ProcessBuilder command) throws IOException, InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException("interrupted before " + command.command().getFirst() + " started");
        return withoutJvmNotes(command).start();
    }

    /** The variables a JVM announces on its error stream ("Picked up JAVA_TOOL_OPTIONS: …") before anything of its own. */
    private static final List<String> JVM_NOTES = List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");

    /**
     * {@code command} without the variables a child JVM would announce: its note read as its answer (a bridge's setup
     * failing "because" of it). Every program Unichat reads starts through here, and so does any a test reads.
     */
    public static ProcessBuilder withoutJvmNotes(ProcessBuilder command) {
        command.environment().keySet().removeAll(JVM_NOTES);
        return command;
    }

    private static final java.util.concurrent.ScheduledExecutorService LIMITS =
            java.util.concurrent.Executors.newSingleThreadScheduledExecutor(Threads.daemon("process-limit"));

    private record Ran(boolean finished, int exit, ByteArrayOutputStream out) {}

    private static Ran run(ProcessBuilder command, Limit limit, @Nullable String input, @Nullable Consumer<String> eachLine)
            throws IOException, InterruptedException {
        Process p = start(command);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AtomicLong heard = new AtomicLong(System.nanoTime());
        Thread reader = Thread.ofPlatform().daemon().name("process-output").start(() -> read(p, out, eachLine, heard));
        try {
            if (input == null) closeInput(p);
            else Thread.ofPlatform().daemon().name("process-input").start(() -> feed(p, input));
            boolean finished = waitFor(p, limit, heard);
            if (!finished) stop(p);
            reader.join(READER_GRACE_MS);
            return new Ran(finished, finished ? p.exitValue() : -1, out);
        } finally {
            if (p.isAlive()) stop(p);
        }
    }

    /**
     * The last {@code n} lines that say something, joined by " | ": a program ends with its reason. Empty when there's
     * none.
     */
    public static String lastLines(String output, int n) {
        List<String> lines = output.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        return String.join(" | ", lines.subList(Math.max(0, lines.size() - n), lines.size()));
    }

    /** Whether it ended within {@code limit}. */
    private static boolean waitFor(Process p, Limit limit, AtomicLong heard) throws InterruptedException {
        long start = System.nanoTime();
        long all = TimeUnit.SECONDS.toNanos(limit.seconds());
        long silence = TimeUnit.SECONDS.toNanos(limit.silentSeconds());
        while (true) {
            long now = System.nanoTime();
            long left = Math.min(all - (now - start), silence - (now - heard.get()));
            if (p.waitFor(Math.max(0, left), TimeUnit.NANOSECONDS)) return true;
            if (left <= 0) return false;
        }
    }

    /** Reads to the end whatever happens to the rest: a process nobody reads from stops in write(). */
    private static void read(Process p, ByteArrayOutputStream out, @Nullable Consumer<String> eachLine, AtomicLong heard) {
        try (InputStream in = p.getInputStream()) {
            ByteArrayOutputStream line = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) {
                heard.set(System.nanoTime());
                out.write(buf, 0, n);
                if (eachLine != null) split(buf, n, line, eachLine);
            }
            if (eachLine != null && line.size() > 0) eachLine.accept(line.toString(StandardCharsets.UTF_8));
        } catch (IOException ended) {
            // Killed, or its pipe closed.
        }
    }

    /** A carriage return ends a line too (progress bars). */
    private static void split(byte[] buf, int n, ByteArrayOutputStream line, Consumer<String> eachLine) {
        for (int i = 0; i < n; i++) {
            byte b = buf[i];
            if (b == '\n' || b == '\r') {
                if (line.size() > 0) eachLine.accept(line.toString(StandardCharsets.UTF_8));
                line.reset();
            } else {
                line.write(b);
            }
        }
    }

    private static void feed(Process p, String input) {
        try (OutputStream in = p.getOutputStream()) {
            in.write(input.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // It exited without reading it all: its exit code says why.
        }
    }

    private static void closeInput(Process p) {
        try {
            p.getOutputStream().close();
        } catch (IOException gone) {
            // It already exited.
        }
    }

    /** It and its children (a shell's, a node script's): one left behind keeps running and holding its files. */
    @SuppressFBWarnings(value = "RV_RETURN_VALUE_IGNORED_NO_SIDE_EFFECT", justification = "Process.destroyForcibly kills the process; the Process it returns is the same one")
    private static void stop(Process p) throws InterruptedException {
        p.descendants().forEach(ProcessHandle::destroyForcibly);
        p.destroyForcibly();
        p.waitFor(2, TimeUnit.SECONDS); // on Windows its files can't be deleted until it's gone
    }
}
