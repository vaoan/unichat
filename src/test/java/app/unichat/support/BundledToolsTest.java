package app.unichat.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Programs the person installed, looked for on the PATH, in the usual folders and where the caller says. */
class BundledToolsTest {
    @Test
    void aProgramIsFoundWhereTheCallerSaysAfterTheUsualPlaces(@TempDir Path dir) throws Exception {
        String name = "unichat-test-" + java.util.UUID.randomUUID();
        assertNull(BundledTools.installed(name, List.of(dir)), "nowhere yet");
        Path exe = Files.writeString(dir.resolve(name), "#!/bin/sh\n");
        assertTrue(exe.toFile().setExecutable(true));
        assertEquals(exe, BundledTools.installed(name, List.of(dir)));
    }

    /** pip's and npm's own folders too (a Mac app opened from Finder has no shell's PATH): every caller looks in the same ones. */
    @Test
    void theUsualFoldersIncludeTheUsersOwn() {
        assertTrue(BundledTools.usualFolders().contains(Path.of(System.getProperty("user.home")).resolve(".local/bin")));
    }
}
