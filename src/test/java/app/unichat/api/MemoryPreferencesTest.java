package app.unichat.api;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The person's preferences over any store of keys ({@link Preferences}): here one in memory, as a window without the core has. */
class MemoryPreferencesTest {
    private final Preferences p = new MemoryPreferences(Path.of("datos"));

    /**
     * Core's preferences before the core is wired had the folder "unichat" in the system's temp folder (CodeQL's
     * local-temp-file-or-directory-information-disclosure): another user could make it first, or read what was pasted
     * there. Without a folder given, it's one of its own, readable only by its user, made once.
     */
    @Test
    void withoutAFolderItsOwnIsPrivateAndMadeOnce() throws Exception {
        MemoryPreferences own = new MemoryPreferences();
        Path dir = own.dir();
        assertTrue(java.nio.file.Files.isDirectory(dir));
        assertEquals(dir, own.dir(), "made once");
        Path shared = Path.of(System.getProperty("java.io.tmpdir")).resolve("unichat");
        assertNotEquals(shared, dir, "never the shared name");
        if (dir.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"), java.nio.file.Files.getPosixFilePermissions(dir));
        }
        java.nio.file.Files.delete(dir);
    }

    /**
     * The core's preferences before any are set have a folder of their own, never a name every process shares, and it's
     * gone with the process with what was written in it: one per start never piles up.
     */
    @Test
    @edu.umd.cs.findbugs.annotations.SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "this JVM's own java and class path, in a test")
    void itsOwnFolderGoesWithTheProcessWithWhatWasWrittenInIt(@org.junit.jupiter.api.io.TempDir Path tmp) throws Exception {
        String javaBin = app.unichat.ThisJava.binary();
        Process child = new ProcessBuilder(List.of(javaBin, "-cp", System.getProperty("java.class.path"), "-Djava.io.tmpdir=" + tmp,
                "-Djava.awt.headless=true", MemoryPreferencesExit.class.getName())).redirectErrorStream(true).start();
        String said = new String(child.getInputStream().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        assertEquals(0, child.waitFor(), said);
        String folder = said.strip().lines().reduce((a, b) -> b).orElse(""); // its last line: a JVM may say things first
        assertTrue(folder.startsWith(tmp.toString()) && folder.contains("unichat-"), "a folder of its own: " + said);
        try (var left = java.nio.file.Files.list(tmp)) {
            assertEquals(List.of(), left.map(f -> String.valueOf(f.getFileName())).filter(n -> n.startsWith("unichat-")).toList());
        }
    }

    @Test
    void aValueSetIsReadAndTold() {
        List<String> told = new ArrayList<>();
        p.addListener(told::add);
        p.set("ui.accent", "#112233");
        assertEquals("#112233", p.accent());
        assertEquals("#112233", p.getString("ui.accent", "x"));
        p.clear("ui.accent");
        assertNull(p.getString("ui.accent"));
        assertEquals(List.of("ui.accent", "ui.accent"), told);
        p.removeListener(told::add); // another reference: the listener stays
        p.clear("ui.accent"); // nothing there: nothing told
        assertEquals(2, told.size());
    }

    @Test
    void theTypedOnesKeepTheirDefaultsAndLimits() {
        assertEquals(Preferences.Theme.SYSTEM, p.theme());
        assertTrue(p.sendOnEnter());
        assertEquals(1.0, p.fontScale());
        p.setFontScale(9);
        assertEquals(Preferences.MAX_FONT_SCALE, p.fontScale());
        p.set("logs.retentionDays", "0");
        assertEquals(1, p.logRetentionDays(), "never under its least");
        p.set("logs.retentionDays", "abc");
        assertEquals(7, p.logRetentionDays(), "unreadable: the default");
        p.setBool("privacy.readReceipts", false);
        assertEquals(Preferences.ReadReceipts.NEVER, p.readReceipts(), "the old switch still read");
        p.set("ui.theme", "PURPLE");
        assertEquals(Preferences.Theme.SYSTEM, p.theme(), "an unknown one: the default");
        p.setAccountAlias("a", "  Trabajo ");
        assertEquals("Trabajo", p.accountAlias("a"));
        p.setAccountAlias("a", " ");
        assertNull(p.accountAlias("a"));
        assertFalse(p.localServer());
    }

    @Test
    void itsFoldersAreUnderItsOwn() {
        assertEquals(Path.of("datos"), p.dir());
        assertEquals(Path.of("datos", "cache"), p.cacheDir());
        p.flush();
    }

    @Test
    void everyPreferenceSetIsTheOneRead() throws Exception {
        int pairs = 0;
        for (java.lang.reflect.Method set : Preferences.class.getMethods()) {
            if (!set.getName().startsWith("set") || set.getParameterCount() != 1 || set.getName().equals("set")) continue;
            String name = Character.toLowerCase(set.getName().charAt(3)) + set.getName().substring(4);
            java.lang.reflect.Method get = Preferences.class.getMethod(name);
            Class<?> type = set.getParameterTypes()[0];
            Object[] values = type == boolean.class ? new Object[] {true, false}
                    : type == int.class && name.equals("discordArchiveDays") ? new Object[] {14, 30} // only the days offered
                    : type == int.class ? new Object[] {142, 143} // above every one's least
                    : type == double.class ? new Object[] {1.2, 1.3}
                    : type == String.class ? new Object[] {"es", "en"}
                    : type.getEnumConstants();
            for (Object v : values) {
                set.invoke(p, v);
                assertEquals(v, get.invoke(p), name);
            }
            pairs++;
        }
        assertTrue(pairs > 30, "the window's preferences: " + pairs);
    }

    @Test
    void theAppsSessionIsReadButNotWritten() {
        assertNull(p.backend());
        assertNull(p.homeserver());
        p.set("session.backend", "demo");
        p.set("matrix.homeserver", "https://matrix.example");
        assertEquals("demo", p.backend());
        assertEquals("https://matrix.example", p.homeserver());
        assertFalse(p.favoritesRebuilt());
    }
}
