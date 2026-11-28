package app.unichat;

import app.unichat.server.LocalServer;
import app.unichat.settings.Settings;

import java.time.Duration;
import java.util.List;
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

    static void stopThenEnd(List<Runnable> stops, Runnable end) {
        stopThenEnd(stops, end, LIMIT);
    }

    /**
     * Runs {@code stops} one after another on a new thread (one failing doesn't keep the rest from stopping), then waits
     * for the settings to be on disk (they're written on a daemon thread, and stopping may change them), then {@code end};
     * after {@code limit}, {@code end} runs anyway (once).
     */
    static void stopThenEnd(List<Runnable> stops, Runnable end, Duration limit) {
        List<Runnable> all = new java.util.ArrayList<>(stops);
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
        Thread deadline = new Thread(() -> {
            try {
                quit.join(Math.max(1, limit.toMillis())); // 0 would wait for good
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
            if (!quit.isAlive()) return;
            System.err.println("Quitting: still stopping after " + limit.toSeconds() + " s; ending anyway");
            endOnce.run();
        }, "quit-deadline");
        deadline.setDaemon(true);
        deadline.start();
    }
}
