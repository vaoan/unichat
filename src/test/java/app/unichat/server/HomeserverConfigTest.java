package app.unichat.server;

import app.unichat.WithLocale;
import java.io.IOException;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class HomeserverConfigTest {
    @TempDir Path dir;

    private String mode(Path f) throws IOException {
        return PosixFilePermissions.toString(Files.getPosixFilePermissions(f));
    }

    /** On a Persian computer the port came out in Persian digits ("port = ۸۰۰۸"), and tuwunel can't read that. */
    @Test
    void thePortIsWrittenInDigitsTheServerReadsInAnyLanguage() {
        String toml = WithLocale.get(WithLocale.PERSIAN, () -> HomeserverConfig.toml(dir, 8008, "localhost", "secret"));
        assertTrue(toml.contains("port = 8008"), toml);
    }

    /**
     * The caches tuwunel sizes by CPU core count (read cache 128 + 64 per core MB, write buffers 48 + 4 per core, and
     * each table's own block cache, ~840 MB of them at a modifier of 0.5 on 10 cores: `server memory-usage`) are cut
     * for one person's server, nothing else changes. At 0.5 the person's tuwunel sat at 611 MB, 432 MB of it RocksDB's.
     */
    @Test
    void theCachesAreSmallForAPersonalServer() {
        String toml = HomeserverConfig.toml(dir, 8008, "localhost", "secret");
        assertTrue(toml.contains("cache_capacity_modifier = 0.1"), toml);
        assertTrue(toml.contains("db_cache_capacity_mb = 64.0"), toml);
        assertTrue(toml.contains("db_write_buffer_capacity_mb = 32.0"), toml);
        assertTrue(toml.contains("allow_federation = false") && toml.contains("allow_registration = true"), toml);
    }

    /**
     * tuwunel 1.9.4 opens RocksDB with a manual WAL flush and atomic flush off: killed after the disk filled, it lost writes
     * already answered 200 and left a room's state chain broken (tuwunel issue 649). Its column families flush together.
     */
    @Test
    void theDatabaseFlushesEveryColumnFamilyTogether() {
        String toml = HomeserverConfig.toml(dir, 8008, "localhost", "secret");
        assertTrue(toml.lines().anyMatch(l -> l.equals("rocksdb_atomic_flush = true")), toml);
    }

    /** The registration token lets anyone create accounts on the server: only the person reads it, like secrets.properties. */
    @Test
    void theTokenFileIsOnlyTheOwners() throws Exception {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        HomeserverConfig.write(dir, 8008, "localhost", "registration-secret");
        Path toml = dir.resolve("tuwunel/tuwunel.toml");
        assertTrue(Files.readString(toml).contains("registration-secret"));
        assertEquals("rw-------", mode(toml));
    }

    /** Its as_token logs in as anyone on the server. */
    @Test
    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "the test opens a file's or folder's permissions on purpose, to see what the code does with it")
    void theDoublePuppetRegistrationIsOnlyTheOwnersAndKeepsItsTokens() throws Exception {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Files.createDirectories(dir.resolve("appservices"));
        HomeserverConfig.writeDoublePuppet(dir, "puppet-secret", "localhost");
        Path f = dir.resolve("appservices/doublepuppet.yaml");
        String first = Files.readString(f);
        assertTrue(first.contains("puppet-secret"));
        assertEquals("rw-------", mode(f));

        Files.setPosixFilePermissions(f, PosixFilePermissions.fromString("rw-r--r--"));
        HomeserverConfig.writeDoublePuppet(dir, "another", "localhost");
        assertEquals(first, Files.readString(f), "tokens must stay stable");
        assertEquals("rw-------", mode(f), "one written by an older Unichat is closed too");
    }
}
