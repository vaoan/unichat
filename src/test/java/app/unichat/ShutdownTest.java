package app.unichat;

import app.unichat.settings.Settings;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Quitting stopped the service and the local server on the UI thread: up to 10 s per bridge, or a whole bridge install,
 * of a window that wouldn't answer ("Not responding" on Windows). They stop on a thread of their own, then the app ends.
 */
class ShutdownTest {
    @Test
    void whatStopsRunsOffTheCallersThreadInOrderThenTheEnd() throws Exception {
        Thread caller = Thread.currentThread();
        List<String> done = new CopyOnWriteArrayList<>();
        CompletableFuture<Thread> ranOn = new CompletableFuture<>();
        CompletableFuture<Void> ended = new CompletableFuture<>();
        var _ = Shutdown.stopThenEnd(List.of(
                () -> {
                    ranOn.complete(Thread.currentThread());
                    done.add("cloud");
                },
                () -> { throw new IllegalStateException("one failing stops nothing else"); },
                () -> done.add("service"),
                () -> done.add("server")), () -> {
                    done.add("end");
                    ended.complete(null);
                });
        ended.get();
        assertNotEquals(caller, ranOn.get());
        assertEquals(List.of("cloud", "service", "server", "end"), done);
    }

    /** A stop that never returns (a hung network call, a server that won't answer) doesn't keep the app from ending. */
    @Test
    void aStopThatHangsDoesntKeepTheAppFromEnding() throws Exception {
        java.util.concurrent.CountDownLatch hung = new java.util.concurrent.CountDownLatch(1);
        CompletableFuture<Void> ended = new CompletableFuture<>();
        try {
            var _ = Shutdown.stopThenEnd(List.of(() -> {
                try {
                    hung.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }), () -> ended.complete(null), java.time.Duration.ZERO);
            ended.get();
        } finally {
            hung.countDown();
        }
    }

    /** The stopping ends before the limit: the app ends once, from the stopping, and the wait for the limit ends with it. */
    @Test
    void stoppingBeforeTheLimitEndsTheAppOnce() throws Exception {
        java.util.concurrent.atomic.AtomicInteger ends = new java.util.concurrent.atomic.AtomicInteger();
        var _ = Shutdown.stopThenEnd(List.of(() -> { }), ends::incrementAndGet, java.time.Duration.ofDays(1)).get();
        assertEquals(1, ends.get());
    }

    /** The limit came first, then the hung stop returned after all: the app had already been ended, and isn't again. */
    @Test
    void aStopThatReturnsAfterTheLimitDoesntEndTheAppAgain() throws Exception {
        java.util.concurrent.CountDownLatch hung = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger ends = new java.util.concurrent.atomic.AtomicInteger();
        CompletableFuture<Void> ended = new CompletableFuture<>();
        CompletableFuture<Void> over = Shutdown.stopThenEnd(List.of(() -> {
            try {
                hung.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }), () -> {
            ends.incrementAndGet();
            ended.complete(null);
        }, java.time.Duration.ZERO);
        ended.get();
        hung.countDown();
        over.get();
        assertEquals(1, ends.get());
    }

    /** The limit leaves the local server its whole stop: the bridges, then tuwunel with its grace. */
    @Test
    void theLimitLeavesTheLocalServerItsWholeStop() {
        assertTrue(Shutdown.LIMIT.compareTo(app.unichat.server.LocalServer.LONGEST_STOP) > 0, Shutdown.LIMIT.toString());
    }

    /** Settings are written on a daemon thread, which the end doesn't wait for: what stopping changed reaches the disk first. */
    @Test
    void theSettingsAreOnDiskBeforeTheEnd() throws Exception {
        Settings settings = Settings.get();
        String value = UUID.randomUUID().toString();
        CompletableFuture<String> onDiskAtTheEnd = new CompletableFuture<>();
        try {
            var _ = Shutdown.stopThenEnd(List.of(() -> settings.set("window.test", value)), () -> {
                try {
                    onDiskAtTheEnd.complete(Files.readString(settings.dir().resolve("session.properties")));
                } catch (IOException e) {
                    onDiskAtTheEnd.completeExceptionally(e);
                }
            });
            assertTrue(onDiskAtTheEnd.get().contains(value));
        } finally {
            settings.set("window.test", null);
            settings.flush();
        }
    }

    /** What the window told its place last (a draft typed as it quit) is on disk before the end: both are written on daemon threads. */
    @Test
    void theWindowsPlaceIsOnDiskBeforeTheEnd() throws Exception {
        app.unichat.service.WindowStates states = app.unichat.service.WindowStates.shared();
        app.unichat.ui.KeptPlace kept = new app.unichat.ui.KeptPlace(states.of("shutdown-test"));
        String value = UUID.randomUUID().toString();
        CompletableFuture<String> onDiskAtTheEnd = new CompletableFuture<>();
        try {
            var _ = Shutdown.stopThenEnd(List.of(() -> kept.setDraft("!shutdown-test", value)), () -> {
                try {
                    onDiskAtTheEnd.complete(Files.readString(Settings.get().dir().resolve("windows.json")));
                } catch (IOException e) {
                    onDiskAtTheEnd.completeExceptionally(e);
                }
            });
            assertTrue(onDiskAtTheEnd.get().contains(value));
        } finally {
            states.of("shutdown-test").setDraft("!shutdown-test", "");
            states.flush();
        }
    }
}
