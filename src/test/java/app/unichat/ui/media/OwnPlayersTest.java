package app.unichat.ui.media;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A test's folder counts as released only once nothing holds a file in it open, and the check leaves it as it was. */
class OwnPlayersTest {
    @TempDir Path dir;

    @Test
    void closedFilesAreReleasedAndLeftAsTheyWere() throws IOException {
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "frames");
        assertTrue(OwnPlayers.released(dir));
        assertEquals("frames", Files.readString(clip));
        try (var all = Files.list(dir)) {
            assertEquals(1, all.count(), "nothing left beside it");
        }
    }

    /** What JavaFX's player does with its file (a RandomAccessFile): Windows can't delete it until it's closed. */
    @Test
    @EnabledOnOs(OS.WINDOWS)
    void aFileHeldOpenIsNotReleasedOnWindows() throws IOException {
        Path clip = Files.writeString(dir.resolve("clip.mp4"), "frames");
        try (RandomAccessFile open = new RandomAccessFile(clip.toFile(), "r")) {
            assertFalse(OwnPlayers.released(dir), "held by " + open);
        }
        assertTrue(OwnPlayers.released(dir));
    }
}
