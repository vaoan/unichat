package app.unichat;

import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.OverlappingFileLockException;
import java.nio.charset.StandardCharsets;
import java.nio.file.ClosedWatchServiceException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;

/**
 * One Unichat per data folder. Windows starts a second one when the app is opened again while the first sits in the tray
 * (macOS brings the running one forward by itself): the second took the first's local server for a leftover and ended it,
 * and the first then tried for hours to start its own again on a database the second's held.
 *
 * <p>The first holds a lock on {@code unichat.lock} for as long as it runs (the system lets it go however it ends). One
 * that finds it held leaves {@code show.request} beside it and ends; the first, watching the folder, shows its window.
 */
final class OneInstance implements AutoCloseable {
    static final String LOCK = "unichat.lock";
    static final String SHOW = "show.request";

    /** This run's claim, once {@link #first} took it; null in tests, snapshots and where the system keeps to one. */
    private static volatile @Nullable OneInstance current;

    private final Path dir;
    /** Open, and so locked, until this run ends. */
    private final FileChannel channel;
    private volatile @Nullable WatchService watching;

    private OneInstance(Path dir, FileChannel channel) {
        this.dir = dir;
        this.channel = channel;
    }

    /**
     * Whether this run is the only Unichat on {@code dir} and may go on; when another is, that one was asked to show its
     * window. A folder that can't be locked doesn't keep Unichat from opening.
     */
    static boolean first(Path dir) {
        OneInstance held = current; // NOPMD: CloseResource, this run's claim, held until it ends
        if (held != null && held.dir.toAbsolutePath().normalize().equals(dir.toAbsolutePath().normalize())) return true; // this run took it already: the plain start, before its core
        try {
            OneInstance mine = claim(dir); // NOPMD: CloseResource, held for as long as Unichat runs: that is the claim
            if (mine == null) return false;
            current = mine;
        } catch (IOException e) {
            System.err.println("Could not check for another Unichat: " + e);
        }
        return true;
    }

    /** Lets this run's claim go (tests: a run's claim is held until it ends). */
    static void letGo() throws IOException {
        OneInstance held = current; // NOPMD: CloseResource, closed on the next line
        current = null;
        if (held != null) held.close();
    }

    /** This run's claim on its folder, or null when it has none (tests, a folder that couldn't be locked). */
    static @Nullable OneInstance current() { return current; }

    /** {@code show} runs each time another Unichat was opened on this run's folder; nothing without a claim. */
    static void whenAsked(Runnable show) {
        OneInstance mine = current; // NOPMD: CloseResource, this run's claim, held until it ends
        if (mine != null) mine.onShow(show);
    }

    /** Whether a Unichat holds {@code dir} now; it asks nothing of that one (no {@link #SHOW} left). */
    static boolean held(Path dir) {
        Path lock = dir.resolve(LOCK);
        if (!Files.exists(lock)) return false;
        try (FileChannel channel = FileChannel.open(lock, StandardOpenOption.WRITE)) {
            try (java.nio.channels.FileLock probe = channel.tryLock()) {
                return probe == null; // taken here: nobody held it, and it goes with the try
            }
        } catch (OverlappingFileLockException heldByThisProcess) {
            return true;
        } catch (IOException e) {
            return false; // a lock that can't be read holds nothing
        }
    }

    /** The claim on {@code dir}, or null when another Unichat holds it: {@code show.request} was left for that one. */
    static @Nullable OneInstance claim(Path dir) throws IOException {
        Files.createDirectories(dir);
        FileChannel channel = FileChannel.open(dir.resolve(LOCK), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        boolean mine;
        try {
            mine = channel.tryLock() != null;
        } catch (OverlappingFileLockException heldByThisProcess) {
            mine = false;
        } catch (IOException e) {
            channel.close();
            throw e;
        }
        if (mine) return new OneInstance(dir, channel);
        channel.close();
        Files.writeString(dir.resolve(SHOW), Long.toString(System.currentTimeMillis()), StandardCharsets.UTF_8);
        return null;
    }

    /** Runs {@code show} for each request left in the folder, one left before this was called included. */
    void onShow(Runnable show) {
        try {
            WatchService watch = dir.getFileSystem().newWatchService(); // NOPMD: CloseResource, watched until close() or the run ends
            watching = watch;
            dir.register(watch, StandardWatchEventKinds.ENTRY_CREATE, StandardWatchEventKinds.ENTRY_MODIFY);
            Thread follower = new Thread(() -> follow(watch, show), "one-instance");
            follower.setDaemon(true);
            follower.start();
        } catch (IOException e) {
            System.err.println("Another Unichat opened later won't show this window: " + e);
        }
    }

    private void follow(WatchService watch, Runnable show) {
        try {
            if (taken()) show.run();
            while (true) {
                WatchKey key = watch.take();
                key.pollEvents();
                if (taken()) show.run();
                if (!key.reset()) return;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ClosedWatchServiceException closed) {
            // This run is ending.
        }
    }

    /** Whether a request was there, now removed. One still being written is seen again when its writing ends. */
    private boolean taken() {
        try {
            return Files.deleteIfExists(dir.resolve(SHOW));
        } catch (IOException e) {
            return false;
        }
    }

    /** Lets the folder go (tests; the app keeps it until it ends). */
    @Override
    public void close() throws IOException {
        WatchService watch = watching; // NOPMD: CloseResource, closed on the next line
        if (watch != null) watch.close();
        channel.close();
    }
}
