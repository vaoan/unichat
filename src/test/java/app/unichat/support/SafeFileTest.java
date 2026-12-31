package app.unichat.support;

import app.unichat.OwnerOnly;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SafeFileTest {
    @TempDir Path dir;

    private boolean posix() { return OwnerOnly.posix(dir); }

    @Test
    void createsAndReplaces() throws Exception {
        Path f = dir.resolve("a.json");
        SafeFile.replace(f, new byte[]{1}, false);
        SafeFile.replace(f, new byte[]{2}, false);
        assertEquals(2, Files.readAllBytes(f)[0]);
        assertFalse(Files.exists(dir.resolve("a.json.tmp")));
    }

    /** On every system, as {@code OwnerOnly} says it there (Windows: nobody beyond its folder's). */
    @Test
    void secretsAreOnlyTheOwners() throws Exception {
        Path f = dir.resolve("secrets.properties");
        SafeFile.replace(f, new byte[]{1}, true);
        OwnerOnly.file(f);
    }

    /**
     * Into a folder others may enter (a place the person chose), a secret's temp is made in a private folder of its own
     * on Windows, so nobody opens it before it's restricted; the file ends up owner-only and nothing else is left there.
     */
    @Test
    void aSecretInAnOpenFolderLeavesOnlyItself() throws Exception {
        Path open = Files.createDirectories(dir.resolve("chosen"));
        if (OwnerAcl.applies(open)) assertFalse(OwnerAcl.alone(open, true), "a folder that took its own folder's entries");
        Path f = open.resolve("recovery-code.txt");
        SafeFile.replace(f, "code".getBytes(UTF_8), true);
        OwnerOnly.file(f);
        try (var listed = Files.list(open)) {
            assertEquals(java.util.List.of(f), listed.toList());
        }
        assertEquals("code", Files.readString(f));
    }

    @Test
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "the test opens a file's or folder's permissions on purpose, to see what the code does with it")
    void aLooseFileBecomesPrivate() throws Exception {
        assumeTrue(posix());
        Path f = dir.resolve("secrets.properties");
        Files.writeString(f, "old");
        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-r--r--"));
        SafeFile.replace(f, new byte[]{1}, true);
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f)));
    }

    /** A crash leaves a temp file behind: its loose mode, or a link in its place, must not decide anything. */
    @Test
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "the test opens a file's or folder's permissions on purpose, to see what the code does with it")
    void aLeftoverTempDecidesNothing() throws Exception {
        assumeTrue(posix());
        Path f = dir.resolve("s");
        Path leftover = dir.resolve("s.tmp");
        Files.writeString(leftover, "old");
        Files.setPosixFilePermissions(leftover, PosixFilePermissions.fromString("rw-rw-rw-"));
        SafeFile.replace(f, new byte[]{1}, true);
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(f)));

        Path elsewhere = dir.resolve("elsewhere");
        Files.writeString(elsewhere, "mine");
        Files.createSymbolicLink(leftover, elsewhere);
        SafeFile.replace(f, new byte[]{2}, true);
        assertEquals("mine", Files.readString(elsewhere));
        assertEquals(2, Files.readAllBytes(f)[0]);
    }

    @Test
    void aFailureLeavesTheOldThingAndNoTemp() throws Exception {
        Path f = Files.createDirectories(dir.resolve("full"));
        Files.writeString(f.resolve("inside"), "keep");
        assertThrows(IOException.class, () -> SafeFile.replace(f, new byte[]{1}, false));
        assertTrue(Files.exists(f.resolve("inside")));
        assertFalse(Files.exists(dir.resolve("full.tmp")));
    }

    @Test
    @SuppressWarnings("InputStreamSlowMultibyteRead") // a stream that fails after three bytes: its speed doesn't matter
    @SuppressFBWarnings(value = "OS_OPEN_STREAM", justification = "in memory, nothing to close (as its NOPMD says)")
    void aFailureWhileWritingLeavesTheOldFileAndNoTemp() throws Exception {
        Path f = Files.writeString(dir.resolve("video.mp4"), "old");
        InputStream cut = new InputStream() { // NOPMD: CloseResource, in memory, nothing to close
            private int left = 3;

            @Override
            public int read() throws IOException {
                if (left-- > 0) return 'x';
                throw new IOException("cut short");
            }
        };
        assertThrows(IOException.class, () -> SafeFile.at(f, ".part").copy(cut));
        assertEquals("old", Files.readString(f));
        assertFalse(Files.exists(dir.resolve("video.mp4.part")));
    }

    @Test
    void aRefusalBeforeTheMoveLeavesTheOldFileAndNoTemp() throws Exception {
        Path f = Files.writeString(dir.resolve("uv"), "old");
        Path[] seen = new Path[1];
        assertThrows(IOException.class, () -> SafeFile.at(f, ".part").beforeMove(part -> {
            seen[0] = part;
            assertEquals("new", Files.readString(part), "the whole file, before it takes the name");
            throw new IOException("wrong checksum");
        }).write("new".getBytes(UTF_8)));
        assertEquals(dir.resolve("uv.part"), seen[0]);
        assertEquals("old", Files.readString(f));
        assertFalse(Files.exists(seen[0]));
    }

    @Test
    void aStreamIsCopiedAndLeftOpenThroughAHiddenTemp() throws Exception {
        Path f = dir.resolve("sub").resolve("a.bin");
        boolean[] closed = {false};
        InputStream in = new ByteArrayInputStream(new byte[] {1, 2, 3}) {
            @Override
            public void close() { closed[0] = true; }
        };
        SafeFile file = SafeFile.at(f, ".part").hidden();
        assertEquals(dir.resolve("sub").resolve(".a.bin.part"), file.part());
        file.copy(in);
        assertArrayEquals(new byte[] {1, 2, 3}, Files.readAllBytes(f));
        assertFalse(closed[0], "an archive's next entry may follow");
        assertFalse(Files.exists(file.part()));
    }

    /** Jackson closes what it writes to: the file is still synced and complete. */
    @Test
    void contentThatClosesItsStreamIsStillWrittenWhole() throws Exception {
        Path f = dir.resolve("q.json");
        SafeFile.at(f).write(out -> {
            out.write("[1]".getBytes(UTF_8));
            out.close();
        });
        assertEquals("[1]", Files.readString(f));
    }
}
