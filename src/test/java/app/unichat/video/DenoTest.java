package app.unichat.video;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DenoTest {
    @TempDir Path dir;

    @AfterEach
    void unset() {
        System.clearProperty("unichat.deno");
    }

    @Test
    void theOneSetIsTheOnlyOneConsidered() throws Exception {
        Path deno = Files.writeString(dir.resolve("deno"), "#!/bin/sh\n");
        assertTrue(deno.toFile().setExecutable(true));
        System.setProperty("unichat.deno", deno.toString());
        assertEquals(deno, Deno.find());
        System.setProperty("unichat.deno", dir.resolve("none").toString());
        assertNull(Deno.find(), "set but missing: none, not another one");
    }

    @Test
    void denosOwnInstallerFolderIsLookedIn() {
        assertTrue(Deno.places().contains(Path.of(System.getProperty("user.home"), ".deno", "bin")), Deno.places().toString());
    }
}
