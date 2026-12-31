package app.unichat.support;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What's one of the uploads, and what never is. */
class UploadFolderTest {
    @Test
    void aFileThatIsntThereIsntOneOfThem() {
        assertFalse(UploadFolder.holds(UploadFolder.path().resolve("never-made")));
        UploadFolder.discard(UploadFolder.path().resolve("never-made")); // nothing to delete: fine
    }

    @Test
    void anUploadIsDiscardedWithItsEmptyFolderAndAFileOfThePersonsIsLeft(@org.junit.jupiter.api.io.TempDir Path theirs) throws Exception {
        Path own = Folders.ownerOnly(UploadFolder.path().resolve(Randoms.hex(8)));
        Path upload = Files.writeString(own.resolve("cookies.txt"), "x");
        assertTrue(UploadFolder.holds(upload));
        UploadFolder.discard(upload);
        assertFalse(Files.exists(own), "the upload and its folder, once empty");
        Path mine = Files.writeString(theirs.resolve("cookies.txt"), "x");
        UploadFolder.discard(mine);
        assertTrue(Files.exists(mine), "a file of the person's own is never touched");
    }
}
