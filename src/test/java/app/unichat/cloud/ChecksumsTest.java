package app.unichat.cloud;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ChecksumsTest {
    @Test
    void aKindNotKnownHereHasNoChecksum(@TempDir Path dir) throws Exception {
        Path f = Files.writeString(dir.resolve("a.txt"), "hola");
        assertEquals("99800b85d3383e3a2fb45eb7d0066a4879a9dad0", Checksums.of(f, Checksums.SHA1));
        assertNull(Checksums.of(f, "md5"), "never another algorithm's: it would never match");
    }

    /** No checksum to compare, the copy up there is judged by its size. */
    @Test
    void withoutAChecksumTheSizeDecides() {
        assertEquals(Checksums.Verdict.SAME, Checksums.decide(10, null, new Storage.RemoteFile(10, "md5", "abc")));
    }
}
