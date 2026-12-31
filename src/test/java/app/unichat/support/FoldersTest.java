package app.unichat.support;

import app.unichat.OwnerOnly;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

class FoldersTest {
    @Test
    void whatsInAFolderLongerThanItsTimeGoesTheRestStays(@TempDir Path tmp) throws Exception {
        Path old = Files.createDirectories(tmp.resolve("capture-1"));
        Files.writeString(old.resolve("a.png"), "x");
        Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.from(java.time.Instant.now().minus(java.time.Duration.ofDays(2))));
        Path recent = Files.createDirectories(tmp.resolve("capture-2"));
        Folders.deleteOlderThan(tmp, java.time.Duration.ofDays(1));
        assertFalse(Files.exists(old), "a day old: gone, with what was in it");
        assertTrue(Files.exists(recent));
        Folders.deleteOlderThan(tmp.resolve("nada"), java.time.Duration.ofDays(1)); // no folder: nothing to do
    }

    /**
     * The time is the clock given (a test's), and an entry whose time can't be read (a link to nothing, its time read
     * through it) doesn't keep the rest: among many old ones, wherever the folder lists it, they all go.
     */
    @Test
    void whatsOldByTheClockGivenGoesEachOnItsOwn(@TempDir Path tmp) throws Exception {
        java.time.Instant now = java.time.Instant.parse("2026-12-21T12:00:00Z");
        java.util.List<Path> old = new java.util.ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Path o = Files.createDirectories(tmp.resolve("old-" + i));
            Files.setLastModifiedTime(o, java.nio.file.attribute.FileTime.from(now.minus(java.time.Duration.ofHours(25))));
            old.add(o);
        }
        Path fresh = Files.createDirectories(tmp.resolve("fresh"));
        Files.setLastModifiedTime(fresh, java.nio.file.attribute.FileTime.from(now.minus(java.time.Duration.ofHours(23))));
        try {
            Files.createSymbolicLink(tmp.resolve("a-link-to-nothing"), tmp.resolve("gone"));
        } catch (UnsupportedOperationException | IOException noLinksHere) {
            // Windows without the right to make links: the clock's part still holds
        }
        Folders.deleteOlderThan(tmp, java.time.Duration.ofDays(1), java.time.Clock.fixed(now, java.time.ZoneOffset.UTC));
        for (Path o : old) assertFalse(Files.exists(o), o.toString());
        assertTrue(Files.exists(fresh));
    }

    @Test
    void aPrivateFolderIsTheOwnersAlone(@TempDir Path tmp) throws Exception {
        Path made = Folders.ownerOnly(tmp.resolve("texts/here"));
        assertTrue(Files.isDirectory(made));
        OwnerOnly.folder(made);
        assertEquals(made, Folders.ownerOnly(made), "there already: fine");
    }

    /** Where the folder can't be kept private (here it can't even be made), that's said and nothing stops. */
    @Test
    void aFolderThatCantBeKeptPrivateStopsNothing(@TempDir Path tmp) throws Exception {
        Path notAFolder = Files.writeString(tmp.resolve("data"), "a file");
        Folders.ownerOnlyIfItCan(notAFolder.resolve("server"));
        assertFalse(Files.exists(notAFolder.resolve("server")));
    }

    @TempDir Path dir;

    private Path tree() throws IOException {
        Path root = Files.createDirectories(dir.resolve("perfil/Default/Network"));
        Files.writeString(root.resolve("Cookies"), "x");
        Files.writeString(dir.resolve("perfil/Local State"), "y");
        return dir.resolve("perfil");
    }

    @Test
    void deletesAWholeTree() throws Exception {
        Path root = tree();
        Folders.delete(root);
        assertFalse(Files.exists(root));
    }

    @Test
    void aMissingFolderIsFine() {
        assertDoesNotThrow(() -> Folders.delete(dir.resolve("nada")));
        assertDoesNotThrow(() -> Folders.deleteQuietly(dir.resolve("nada")));
        assertDoesNotThrow(() -> Folders.deleteQuietly(null));
    }

    @Test
    void aLinkIsRemovedNotFollowed() throws Exception {
        assumeFalse(Os.windows(), "links need privileges there");
        Path outside = Files.createDirectories(dir.resolve("afuera"));
        Files.writeString(outside.resolve("mio.txt"), "z");
        Path root = tree();
        Files.createSymbolicLink(root.resolve("enlace"), outside);

        Folders.delete(root);

        assertFalse(Files.exists(root));
        assertTrue(Files.exists(outside.resolve("mio.txt")));
    }

    /** A signed-in browser profile is what this is for: one stubborn folder mustn't save the cookies beside it. */
    @Test
    void whatResistsDoesntSaveTheRest() throws Exception {
        assumeFalse(Os.windows(), "file modes");
        Path root = tree();
        Path before = Files.createDirectories(root.resolve("a"));
        Path locked = Files.createDirectories(root.resolve("m"));
        Path after = Files.createDirectories(root.resolve("z"));
        Files.writeString(before.resolve("sesion"), "1");
        Files.writeString(locked.resolve("dentro"), "2");
        Files.writeString(after.resolve("sesion"), "3");
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"));
        try {
            Folders.deleteQuietly(root);
            assertTrue(Files.exists(locked), "this one resisted");
            assertFalse(Files.exists(before), "before it");
            assertFalse(Files.exists(after), "after it");
            assertFalse(Files.exists(root.resolve("Default")));

            assertThrows(IOException.class, () -> Folders.delete(root), "the throwing one says so");
        } finally {
            Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("rwx------"));
        }
    }
}
