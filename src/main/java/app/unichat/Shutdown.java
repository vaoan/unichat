package app.unichat;

import app.unichat.server.LocalServer;
import app.unichat.settings.Settings;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Quitting: what has to stop (the cloud, the service, the local server) stops on a thread of its own, in order, and only
 * then the app ends. On the UI thread it froze the window up to 10 s per bridge, or for a whole bridge install.
 */
final class Shutdown {
    /**
     * How long stopping may take before the app ends anyway: the local server's whole stop and some for the rest. Ending
     * runs the server's shutdown hook, which still waits for its processes being stopped, so none is cut short.
     */
    static final Duration LIMIT = LocalServer.LONGEST_STOP.plusSeconds(15);

    private Shutdown() { }

    static CompletableFuture<Void> stopThenEnd(List<Runnable> stops, Runnable end) {
        return stopThenEnd(stops, end, LIMIT);
    }

    /**
     * Runs {@code stops} one after another on a new thread (one failing doesn't keep the rest from stopping), then waits
     * for the window's place (drafts too) and the settings to be on disk (they're written on a daemon thread, and stopping may change them), then {@code end};
     * after {@code limit}, {@code end} runs anyway, and only once either way. Done when both the stopping and the wait are over.
     */
    static CompletableFuture<Void> stopThenEnd(List<Runnable> stops, Runnable end, Duration limit) {
        List<Runnable> all = new java.util.ArrayList<>(stops);
        all.add(app.unichat.ui.KeptPlace::flush); // what the window told its place, then the place on disk
        all.add(app.unichat.service.WindowStates::flushShared);
        all.add(Settings.get()::flush);
        AtomicBoolean ended = new AtomicBoolean();
        Runnable endOnce = () -> {
            if (ended.compareAndSet(false, true)) end.run();
        };
        Thread quit = new Thread(() -> {
            for (Runnable stop : all) {
                try {
                    stop.run();
                } catch (RuntimeException e) {
                    System.err.println("Quitting: " + e);
                }
            }
            endOnce.run();
        }, "quit");
        quit.start();
        CompletableFuture<Void> over = new CompletableFuture<>();
        Thread deadline = new Thread(() -> {
            try {
                quit.join(Math.max(1, limit.toMillis())); // 0 would wait for good
                if (quit.isAlive()) {
                    System.err.println("Quitting: still stopping after " + limit.toSeconds() + " s; ending anyway");
                    endOnce.run();
                }
                quit.join();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                over.complete(null);
            }
        }, "quit-deadline");
        deadline.setDaemon(true);
        deadline.start();
        return over;
    }
}
