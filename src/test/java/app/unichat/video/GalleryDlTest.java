package app.unichat.video;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GalleryDlTest {
    @TempDir Path dir;

    @AfterEach
    void unset() {
        System.clearProperty("unichat.galleryDl");
    }

    @Test
    void theOneSetIsTheOnlyOneConsidered() throws Exception {
        Path galleryDl = Files.writeString(dir.resolve("gallery-dl"), "#!/bin/sh\n");
        assertTrue(galleryDl.toFile().setExecutable(true));
        System.setProperty("unichat.galleryDl", galleryDl.toString());
        assertEquals(galleryDl, GalleryDl.find());
        System.setProperty("unichat.galleryDl", dir.resolve("none").toString());
        assertNull(GalleryDl.find(), "set but missing: none, not another one");
    }
}
