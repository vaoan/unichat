package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** How Unichat starts: one per data folder, on every computer. */
class LauncherTest {
    /**
     * A second Unichat on a folder another holds (the app, or a core alone) ends and asks that one to show itself, on
     * macOS too: there a core alone started beside the app ran the same session twice.
     */
    @Test
    void aSecondUnichatOnAFolderHeldEndsOnEveryComputer(@TempDir Path dir) throws Exception {
        try (OneInstance _ = Present.of(OneInstance.claim(dir))) {
            assertTrue(Launcher.secondOn(dir));
            assertTrue(Files.exists(dir.resolve(OneInstance.SHOW)), "the first was asked to show itself");
        }
    }
}
