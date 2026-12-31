package app.unichat.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A file written outside its owner's lock never gets an older state back from a slower thread. */
class KeptFileTest {
    @TempDir Path dir;

    @Test
    void anOlderVersionWrittenLateIsDropped() throws Exception {
        KeptFile f = new KeptFile(dir.resolve("kept.json"), "test");
        f.write("two".getBytes(StandardCharsets.UTF_8), 2);
        f.write("one".getBytes(StandardCharsets.UTF_8), 1); // made before, written after
        assertEquals("two", Files.readString(f.path()));
        f.write("three".getBytes(StandardCharsets.UTF_8), 3);
        assertEquals("three", Files.readString(f.path()));
    }

    @Test
    void itsOwnersAloneCanReadIt() throws Exception {
        KeptFile f = new KeptFile(dir.resolve("kept.json"), "test");
        f.write("x".getBytes(StandardCharsets.UTF_8), 1);
        if (!System.getProperty("os.name").startsWith("Windows")) {
            assertTrue(Files.getPosixFilePermissions(f.path()).stream().noneMatch(p -> p.name().startsWith("GROUP") || p.name().startsWith("OTHERS")));
        }
    }
}
