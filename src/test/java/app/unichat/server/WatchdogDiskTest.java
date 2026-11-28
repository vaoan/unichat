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
    private final List<String> paused = new ArrayList<>();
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
                (name, why) -> restarted.add(name + ": " + why), (name, why) -> paused.add(name + ": " + why), () -> true, storage);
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
        Watchdog stopped = new Watchdog(Map.of("tuwunel", nobody, "telegram", bridge), () -> List.of("tuwunel", "telegram"),
                new BridgeStates(), (name, why) -> restarted.add(name + ": " + why), (name, why) -> paused.add(name + ": " + why),
                () -> true, storage);
        free = Storage.LOW_BYTES - 1; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        stopped.check();
        assertEquals(List.of("tuwunel: the disk is nearly full"), paused);
        assertTrue(storage.serverStopped(), "the top bar says why");

        for (int round = 0; round < Watchdog.PROBE_FAILURES + 1; round++) stopped.check();
        assertEquals(List.of(), restarted, "stopped on purpose: not answering is no reason to start it");
        assertEquals(Watchdog.PROBE_FAILURES + 2, paused.size(), "asked every round: it may have been started meanwhile");

        free = Storage.ROOM_BYTES;
        stopped.check();
        assertEquals(List.of("tuwunel: the disk has room again", "telegram: the disk has room again"), restarted);
        assertFalse(storage.serverStopped());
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
}
