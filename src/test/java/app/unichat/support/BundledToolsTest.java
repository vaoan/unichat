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

    /** A program named by its property is the only one considered: there or none, never another found elsewhere. */
    @Test
    void aProgramItsPropertyNamesIsTheOnlyOneConsidered(@TempDir Path dir) throws Exception {
        String name = "unichat-test-" + java.util.UUID.randomUUID();
        Path elsewhere = Files.writeString(dir.resolve(name), "#!/bin/sh\n");
        assertTrue(elsewhere.toFile().setExecutable(true));
        String property = "unichat.test." + name;
        assertEquals(elsewhere, BundledTools.installed(property, name, List.of(dir)), "unset: where it's installed");
        Path named = Files.writeString(dir.resolve("named"), "#!/bin/sh\n");
        assertTrue(named.toFile().setExecutable(true));
        try {
            System.setProperty(property, named.toString());
            assertEquals(named, BundledTools.installed(property, name, List.of(dir)));
            System.setProperty(property, dir.resolve("missing").toString());
            assertNull(BundledTools.installed(property, name, List.of(dir)), "named but missing: none");
        } finally {
            System.clearProperty(property);
        }
    }

    /** What only the usual folders hold is found there (ffmpeg in ~/.local/bin, for a Mac app opened from Finder). */
    @Test
    void aProgramInTheUsersOwnFolderIsFoundThereAlone(@TempDir Path home) throws Exception {
        String name = "unichat-test-" + java.util.UUID.randomUUID();
        String before = System.getProperty("user.home");
        try {
            System.setProperty("user.home", home.toString());
            assertNull(BundledTools.inUsualFolders(name), "nowhere yet");
            Path exe = Files.writeString(Files.createDirectories(home.resolve(".local/bin")).resolve(name), "#!/bin/sh\n");
            assertTrue(exe.toFile().setExecutable(true));
            assertEquals(exe, BundledTools.inUsualFolders(name));
        } finally {
            System.setProperty("user.home", before);
        }
    }

    /** pip's and npm's own folders too (a Mac app opened from Finder has no shell's PATH): every caller looks in the same ones. */
    @Test
    void theUsualFoldersIncludeTheUsersOwn() {
        assertTrue(BundledTools.usualFolders().contains(Path.of(System.getProperty("user.home")).resolve(".local/bin")));
    }
}
