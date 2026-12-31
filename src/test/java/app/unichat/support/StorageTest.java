package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StorageTest {
    private long free = 50L << 30;
    private long clock = 1_000_000;

    /** Watching a folder measures its disk (a folder not made yet, its parent's); one that can't be measured is never low. */
    @Test
    void aWatchedFolderIsMeasuredOnItsDisk(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) {
        Storage s = new Storage(() -> 0, () -> clock);
        s.watch(dir.resolve("data"));
        assertTrue(s.free() > 0 && s.free() < Long.MAX_VALUE, "the disk's own free bytes: " + s.free());
        assertEquals(s.free() < Storage.LOW_BYTES, s.low());
        s.watch(dir.resolve("gone").resolve("data")); // its parent isn't there either: can't tell
        assertEquals(Long.MAX_VALUE, s.free());
        assertFalse(s.low());
    }

    @Test
    void underTwoGigabytesFreeIsLowAndListenersHearOfEachChange() {
        Storage s = new Storage(() -> free, () -> clock);
        AtomicInteger told = new AtomicInteger();
        s.addListener(told::incrementAndGet);
        s.check();
        assertFalse(s.low());
        assertEquals(0, told.get(), "nothing changed");

        free = Storage.LOW_BYTES - 1; // NOPMD: UnusedAssignment, read by the fake the next step reaches
        s.check();
        assertTrue(s.low());
        assertEquals(Storage.LOW_BYTES - 1, s.free());
        s.check();
        assertEquals(1, told.get(), "once per change");

        free = 5L << 30;
        s.check();
        assertFalse(s.low());
        assertEquals(2, told.get());
    }

    /** The server stops when the disk is low and starts when it isn't: a margin keeps it from doing both at every write near the line. */
    @Test
    void aLowDiskHasRoomAgainOnlyWithAMarginAboveTheLine() {
        assertEquals(2L << 30, Storage.LOW_BYTES, "stopped well before a database's next write or compaction can fail");
        java.util.concurrent.atomic.AtomicLong left = new java.util.concurrent.atomic.AtomicLong(Storage.LOW_BYTES - 1);
        Storage s = new Storage(left::get, () -> clock);
        s.check();
        assertTrue(s.low());
        left.set(Storage.LOW_BYTES + 1);
        s.check();
        assertTrue(s.low(), "just over the line is still low");
        left.set(Storage.ROOM_BYTES);
        s.check();
        assertFalse(s.low());
        left.set(Storage.ROOM_BYTES - 1);
        s.check();
        assertFalse(s.low(), "and once there's room, only under the line again is low");
    }

    /** The watchdog stopped the server for the disk: the window hears it, to say why nothing arrives. */
    @Test
    void theServerStoppedForTheDiskIsToldOnce() {
        Storage s = new Storage(() -> free, () -> clock);
        AtomicInteger told = new AtomicInteger();
        s.addListener(told::incrementAndGet);
        assertFalse(s.serverStopped());
        s.serverStopped(true);
        s.serverStopped(true);
        assertTrue(s.serverStopped());
        assertEquals(1, told.get());
        s.serverStopped(false);
        assertFalse(s.serverStopped());
        assertEquals(2, told.get());
    }

    @Test
    void aProcessThatCouldntWriteIsFailingForTenMinutesOrUntilItStartsOver() {
        Storage s = new Storage(() -> free, () -> clock);
        s.failed("tuwunel");
        assertEquals(Set.of("tuwunel"), s.failing());
        clock += Storage.FAILING_MS + 1;
        assertEquals(Set.of(), s.failing());

        s.failed("telegram");
        s.startedOver("telegram");
        assertEquals(Set.of(), s.failing());
    }

    @Test
    void anErrorLineSayingTheDiskIsFullIsAFailedWrite() {
        assertTrue(Storage.writeFailed("{\"level\":\"error\",\"error\":\"database or disk is full\",\"message\":\"Failed to save\"}"));
        assertTrue(Storage.writeFailed("{\"level\":\"fatal\",\"error\":\"write /x/facebook.db-wal: no space left on device\"}"));
        assertTrue(Storage.writeFailed("\u001b[31mERROR\u001b[0m tuwunel_database: IO error: No space left on device: While appending to file"));
        assertTrue(Storage.writeFailed("{\"level\":\"error\",\"error\":\"disk I/O error\"}"));
    }

    @Test
    void theSameWordsOutsideAnErrorAreNot() {
        // Message text can reach a bridge's log: only an error line counts, and still only restarts it (with the watchdog's waits).
        assertFalse(Storage.writeFailed("{\"level\":\"info\",\"message\":\"no space left on device\"}"));
        assertFalse(Storage.writeFailed("{\"level\":\"error\",\"message\":\"Error reading from websocket: EOF\"}"));
        assertFalse(Storage.writeFailed("{\"level\":\"info\",\"message\":\"ERROR: no space left on device\"}"), "a JSON line goes by its level");
    }
}
