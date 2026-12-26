package app.unichat.cloak;

import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.api.ProtectionLevel;

import app.unichat.support.I18n;
import app.unichat.support.PathParts;
import app.unichat.support.Processes;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;
import org.jspecify.annotations.Nullable;

/**
 * The picture being protected, one at a time for the whole app (it takes minutes and a good part of the memory), so the
 * bar on top survives the window being rebuilt. Installs first if needed; {@code onDone} gets the protected PNG.
 */
public final class CloakJob implements ImageProtection {
    /** What actually protects: blocking, reports 0..1, stopped by interrupting its thread. */
    interface Runner {
        void install(CloakTool.Progress progress) throws IOException, InterruptedException;

        void protect(Path in, Path out, CloakLevel level, DoubleConsumer progress) throws IOException, InterruptedException;
    }

    private static final CloakJob INSTANCE = new CloakJob(processRunner(CloakTool.standard()));
    /** A run that stops printing for this long is stuck (a step takes a few seconds). */
    static final long SILENCE_SECONDS = 10 * 60;

    private final Runner runner;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Protection status = Protection.IDLE;
    private @Nullable Thread worker;
    /**
     * Which start the status belongs to (guarded by this). A cancelled job's thread can take a while to stop (a download
     * doesn't end at the interrupt): what it reports then is its own job's, never the next one's.
     */
    private long job;

    @SuppressFBWarnings(value = "SING_SINGLETON_HAS_NONPRIVATE_CONSTRUCTOR", justification = "package-private for the tests, which each make their own")
    CloakJob(Runner runner) {
        this.runner = runner;
    }

    public static CloakJob get() { return INSTANCE; }

    @Override
    public Protection status() { return status; }

    @Override
    public void addListener(Runnable l) { listeners.add(l); }

    @Override
    public void removeListener(Runnable l) { listeners.remove(l); }

    /** Starts protecting {@code in} into {@code out}: {@code out} once written, null while busy, cancelled or failed. */
    @Override
    public synchronized CompletableFuture<@Nullable Path> start(Path in, Path out, ProtectionLevel level) {
        if (status.busy()) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("cloak.busy"))); // never "done"
        CompletableFuture<@Nullable Path> done = new CompletableFuture<>();
        String name = PathParts.name(in);
        long id = ++job;
        set(new Protection(Protection.Phase.INSTALLING, name, level, "cloak.install.checking", -1, System.currentTimeMillis(), null));
        worker = Thread.ofPlatform().daemon().name("cloak")
                .start(() -> done.complete(work(id, in, out, CloakLevel.of(level), name) ? out : null));
        return done;
    }

    /** Stops what's going; the bar then goes away. */
    @Override
    public synchronized void cancel() {
        if (!status.busy()) return;
        set(new Protection(Protection.Phase.CANCELLED, status.file(), status.level(), null, 0, 0, null));
        if (worker != null) worker.interrupt();
    }

    /** Takes a finished, failed or cancelled job off the bar. */
    @Override
    public synchronized void dismiss() {
        if (!status.busy()) set(Protection.IDLE);
    }

    @Override
    public boolean canInstall() { return CloakTool.canInstall(); }

    @Override
    public boolean installed() { return CloakTool.standard().isInstalled(); }

    @Override
    public long downloadMb() { return CloakTool.downloadMb(); }

    /** Whether {@code out} was written: not when cancelled, failed or overtaken (its status says which). */
    private boolean work(long id, Path in, Path out, CloakLevel level, String name) {
        try {
            runner.install((key, f) -> update(id, new Protection(Protection.Phase.INSTALLING, name, level.level(), key, f, status.startedMs(), null)));
            long started = System.currentTimeMillis();
            update(id, new Protection(Protection.Phase.PROTECTING, name, level.level(), null, 0, started, null));
            runner.protect(in, out, level, f -> update(id, new Protection(Protection.Phase.PROTECTING, name, level.level(), null, f, started, null)));
            return update(id, new Protection(Protection.Phase.DONE, name, level.level(), null, 1, 0, null));
        } catch (InterruptedException e) {
            return false; // cancelled: the status already says so
        } catch (IOException | RuntimeException e) {
            String why = e.getMessage();
            System.err.println("Image protection failed: " + why);
            update(id, new Protection(Protection.Phase.FAILED, name, level.level(), null, 0, 0, why == null ? I18n.t("cloak.error.run") : why));
            return false;
        }
    }

    /** Job {@code id}'s news, unless it was cancelled meanwhile (or another started since): whether it was taken. */
    private synchronized boolean update(long id, Protection s) {
        if (id != job || !status.busy()) return false;
        set(s);
        return true;
    }

    private void set(Protection s) {
        status = s;
        for (Runnable l : listeners) l.run();
    }

    /** "progress 12 90" → 12/90; -1 for any other line. */
    static double progress(String line) {
        String[] p = line.strip().split(" ");
        if (p.length != 3 || !p[0].equals("progress")) return -1;
        try {
            double done = Double.parseDouble(p[1]);
            double total = Double.parseDouble(p[2]);
            return total > 0 ? Math.min(1, done / total) : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static Runner processRunner(CloakTool tool) {
        return new Runner() {
            @Override
            public void install(CloakTool.Progress progress) throws IOException, InterruptedException {
                tool.install(progress);
            }

            @Override
            public void protect(Path in, Path out, CloakLevel level, DoubleConsumer progress)
                    throws IOException, InterruptedException {
                run(tool.protectCommand(in, out, level), out, progress);
            }
        };
    }

    /** Runs the script, reading its progress; killed when interrupted or silent too long. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "the Python script uv installed, with our own paths (the picture's copy in our cache, absolute) as a list, no shell")
    static void run(List<String> command, Path out, DoubleConsumer progress) throws IOException, InterruptedException {
        Files.createDirectories(PathParts.parent(out));
        Files.deleteIfExists(out);
        Processes.Result r = Processes.capture(new ProcessBuilder(command).redirectErrorStream(true),
                Processes.Limit.whileTalking(SILENCE_SECONDS), null, line -> {
                    double f = progress(line);
                    if (f >= 0) progress.accept(f);
                });
        if (!r.finished()) throw new IOException(I18n.t("cloak.error.run"));
        if (r.exit() != 0 || !Files.isRegularFile(out)) {
            String said = String.join("\n", r.out().lines().filter(l -> progress(l) < 0).toList());
            System.err.println("Image protection: the script failed (exit " + r.exit() + "): " + Processes.lastLines(said, 1));
            throw new IOException(I18n.t("cloak.error.run"));
        }
    }
}
