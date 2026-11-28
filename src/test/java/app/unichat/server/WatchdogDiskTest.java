package app.unichat.server;

import app.unichat.bridge.BridgeStates;
import app.unichat.support.Storage;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The disk filled (2026-11-12): tuwunel and the bridges couldn't write, so nothing new arrived while every process
 * still answered, and it stayed so after there was room again, until Unichat itself started over hours later.
 */
class WatchdogDiskTest {
    private HttpServer everyoneAnswers;
    private long free = 50L << 30;
    private static final long CLOCK = 1_000_000;
    private final List<String> restarted = new ArrayList<>();
    /** Each pause asked for: who, as the watchdog gave them (the supervisor stops the bridges, then the homeserver). */
    private final List<List<String>> paused = new ArrayList<>();
    private Storage storage;
    private Watchdog dog;

    @BeforeEach
    void setUp() throws Exception {
        everyoneAnswers = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        everyoneAnswers.createContext("/", ex -> {
            ex.sendResponseHeaders(200, -1);
            ex.close();
        });
        everyoneAnswers.start();
        int port = everyoneAnswers.getAddress().getPort();
        storage = new Storage(() -> free, () -> CLOCK);
        dog = new Watchdog(Map.of("tuwunel", port, "telegram", port), () -> List.of("tuwunel", "telegram"), new BridgeStates(),
                (name, why) -> restarted.add(name + ": " + why), paused::add, () -> true, storage);
    }

    @AfterEach
    void tearDown() {
        everyoneAnswers.stop(0);
    }

    @Test
    void whenTheDiskHasRoomAgainTheServerAndEveryBridgeStartOver() {
        dog.check();
        assertEquals(List.of(), restarted);

        free = 100L << 20; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        dog.check();
        assertEquals(List.of(), restarted, "with the disk full a restart can't help");

        free = 5L << 30;
        dog.check();
        assertEquals(List.of("tuwunel: the disk has room again", "telegram: the disk has room again"), restarted);

        restarted.clear();
        dog.check();
        assertEquals(List.of(), restarted, "only once");
    }

    /**
     * tuwunel's write-ahead log hit "No space left on device" (2026-11-12, -24), and a kill after that lost writes it had
     * answered: a Discord room's state chain broke (387 "Missing state IDs" since). With the disk nearly full it's stopped
     * cleanly before a write can fail, kept stopped though it no longer answers, and started again once there's room.
     */
    @Test
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "UNENCRYPTED_SERVER_SOCKET", justification = "only to find a free port on 127.0.0.1 that nobody answers, inside the test")
    void withTheDiskNearlyFullTheServerStopsCleanlyUntilThereIsRoom() throws Exception {
        int nobody;
        try (java.net.ServerSocket gone = new java.net.ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            nobody = gone.getLocalPort();
        }
        int bridge = everyoneAnswers.getAddress().getPort();
        // Given the bridge first: the homeserver still starts first once there's room, the bridges need it.
        Watchdog stopped = new Watchdog(Map.of("tuwunel", nobody, "telegram", bridge), () -> List.of("telegram", "tuwunel"),
                new BridgeStates(), (name, why) -> restarted.add(name + ": " + why), paused::add,
                () -> true, storage);
        free = Storage.LOW_BYTES - 1; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        stopped.check();
        assertEquals(List.of(List.of("tuwunel", "telegram")), paused, "the whole server, bridges too");
        assertTrue(storage.serverStopped(), "the top bar says why");

        for (int round = 0; round < Watchdog.PROBE_FAILURES + 1; round++) stopped.check();
        assertEquals(List.of(), restarted, "stopped on purpose: not answering is no reason to start them");
        assertEquals(Watchdog.PROBE_FAILURES + 2, paused.size(), "asked every round: it may have been started meanwhile");

        free = Storage.ROOM_BYTES;
        stopped.check();
        assertEquals(List.of("tuwunel: the disk has room again", "telegram: the disk has room again"), restarted);
        assertFalse(storage.serverStopped());
    }

    /** Switching the local server off (or quitting) while it's held: the top bar stops saying it was stopped for the disk. */
    @Test
    void stoppingTheWatchdogForgetsTheServerWasHeld() {
        free = Storage.LOW_BYTES - 1;
        dog.check();
        assertTrue(storage.serverStopped());
        dog.stop();
        assertFalse(storage.serverStopped());
    }

    /**
     * The shutdown hook stops the processes once the watchdog is stopped: a round still going could start one again
     * meanwhile. Stopping it returns once the round in progress is over.
     */
    @Test
    void stoppingTheWatchdogWaitsForTheRoundInProgress() throws Exception {
        java.util.concurrent.CountDownLatch inRound = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();
        Watchdog slow = new Watchdog(Map.of("tuwunel", everyoneAnswers.getAddress().getPort()), () -> List.of("tuwunel"),
                new BridgeStates(), (name, why) -> { }, names -> {
                    inRound.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    order.add("round over");
                }, () -> true, storage);
        free = Storage.LOW_BYTES - 1;
        Thread round = new Thread(slow::check, "round");
        round.start();
        inRound.await();
        java.util.concurrent.CountDownLatch stopping = new java.util.concurrent.CountDownLatch(1);
        Thread stopper = new Thread(() -> {
            stopping.countDown();
            slow.stop();
            order.add("stopped");
        }, "stopper");
        stopper.start();
        stopping.await();
        // It's waiting (or, wrongly, already done) before the round may end.
        while (stopper.isAlive() && stopper.getState() == Thread.State.RUNNABLE) {
            Thread.onSpinWait();
        }
        release.countDown();
        round.join(); // lesson-ok: test-future-join, a Thread's join, interruptible
        stopper.join(); // lesson-ok: test-future-join, a Thread's join, interruptible
        assertEquals(List.of("round over", "stopped"), order);
    }

    /**
     * Quitting never ended (review, 2026-11-28): the quit held the server's lock and waited for the watchdog's round, whose
     * session keeper was waiting for that same lock; the shutdown hook then waited on the watchdog the quit held. A stop
     * waits for the round only so long, and never holding the watchdog, so both stops return.
     */
    @Test
    void stoppingReturnsThoughTheRoundWaitsForALockTheStopperHolds() throws Exception {
        Object serversLock = new Object();
        java.util.concurrent.CountDownLatch inRound = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger tookIt = new java.util.concurrent.atomic.AtomicInteger();
        Watchdog stuck = new Watchdog(Map.of("tuwunel", everyoneAnswers.getAddress().getPort()), () -> List.of("tuwunel"),
                new BridgeStates(), (name, why) -> { }, () -> true, new Watchdog.SessionKeeper() {
                    @Override public boolean fragile(String bridge) { return false; }
                    @Override public boolean safeToRestart(String bridge) { return true; }
                    @Override public void tick(boolean online, long now) {
                        inRound.countDown();
                        synchronized (serversLock) { // a session brought back takes the server's lock
                            tookIt.incrementAndGet();
                        }
                    }
                });
        stuck.waitForARoundAtMost(java.time.Duration.ZERO);
        Thread round = new Thread(stuck::check, "round");
        synchronized (serversLock) {
            round.start();
            inRound.await();
            stuck.stop(); // the quit, holding the server's lock
            Thread hook = new Thread(stuck::stop, "local-server-shutdown");
            hook.start();
            hook.join(); // lesson-ok: test-future-join, a Thread's join, interruptible
        }
        round.join(); // lesson-ok: test-future-join, a Thread's join, interruptible
        assertEquals(1, tookIt.get(), "the round went on once the stopper let go");
    }

    /**
     * A logout or quit while the server was still starting left a watchdog running (the start ended by starting it), and a
     * round still going after its stop's wait could hold the server for the disk again. Stopped, it starts nothing and
     * holds nothing, until started again.
     */
    @Test
    void stoppedItHoldsNothingAndALaterStartBeginsItAgain() {
        dog.stop();
        free = Storage.LOW_BYTES - 1;
        dog.check();
        assertEquals(List.of(), paused);
        assertFalse(storage.serverStopped());
        dog.cancel();
        assertFalse(dog.started());
        dog.start();
        try {
            assertTrue(dog.started());
            dog.check();
            assertTrue(storage.serverStopped(), "started again, it watches again");
        } finally {
            dog.stop();
        }
    }

    /** Held for the disk, no session is brought back: that would start a bridge the round has just stopped. */
    @Test
    void whileHeldTheSessionKeeperWaits() {
        List<Boolean> ticks = new ArrayList<>();
        Watchdog held = new Watchdog(Map.of("tuwunel", everyoneAnswers.getAddress().getPort()), () -> List.of("tuwunel"),
                new BridgeStates(), (name, why) -> { }, paused::add, () -> true, new Watchdog.SessionKeeper() {
                    @Override public boolean fragile(String bridge) { return false; }
                    @Override public boolean safeToRestart(String bridge) { return true; }
                    @Override public void tick(boolean online, long now) { ticks.add(online); }
                }, storage);
        free = Storage.LOW_BYTES - 1; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        held.check();
        assertEquals(List.of(), ticks);
        free = Storage.ROOM_BYTES;
        held.check();
        assertEquals(List.of(true), ticks);
    }

    @Test
    void oneThatCouldntWriteIsStartedOverOnceThereIsRoom() {
        storage.failed("telegram"); // a dip the 30 s rounds never saw
        dog.check();
        assertEquals(List.of("telegram: it couldn't write to the disk"), restarted);

        restarted.clear();
        dog.check();
        assertEquals(List.of(), restarted, "its failure is forgotten once it starts over");
    }

    @Test
    void whileTheDiskIsFullAFailureWaitsForRoom() {
        free = 10L << 20; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        storage.failed("telegram");
        dog.check();
        assertEquals(List.of(), restarted);

        free = 5L << 30;
        dog.check();
        assertEquals(List.of("tuwunel: the disk has room again", "telegram: the disk has room again"), restarted);
    }

    /**
     * A change of network while the disk is full restarts nothing: a restart can't write either. With room again the
     * one restart is for the disk, and the change of network adds none after it.
     */
    @Test
    void aChangeOfNetworkWithTheDiskFullRestartsNothing() throws Exception {
        int port = everyoneAnswers.getAddress().getPort();
        BridgeStates states = new BridgeStates();
        states.record("telegram", new com.fasterxml.jackson.databind.ObjectMapper().readTree(
                "{\"state_event\":\"TRANSIENT_DISCONNECT\",\"remote_id\":\"1\"}"), CLOCK - 60_000);
        java.util.concurrent.atomic.AtomicReference<java.util.Set<String>> here = new java.util.concurrent.atomic.AtomicReference<>(java.util.Set.of("the hotspot's"));
        java.util.concurrent.atomic.AtomicLong now = new java.util.concurrent.atomic.AtomicLong(CLOCK);
        Watchdog d = new Watchdog(Map.of("telegram", port), () -> List.of("telegram"), states,
                (name, why) -> restarted.add(name + ": " + why), paused::add, () -> true, storage);
        d.addresses(here::get);
        d.clock(now::get);
        free = 100L << 20; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        d.check();
        here.set(java.util.Set.of("the Wi-Fi's"));
        now.addAndGet(1_000);
        d.check();
        now.addAndGet(Watchdog.NETWORK_GRACE_MS);
        d.check();
        assertEquals(List.of(), restarted);
        free = 5L << 30;
        d.check();
        now.addAndGet(Watchdog.NETWORK_GRACE_MS);
        d.check();
        assertEquals(List.of("telegram: the disk has room again"), restarted);
    }
}
