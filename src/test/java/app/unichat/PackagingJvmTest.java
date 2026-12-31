package app.unichat;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The JVM the installed app runs on: with Java's defaults G1 kept the whole 1 GB heap committed while ~265 MB were live
 * (measured with {@code jcmd}: 794 MB resident, 546 MB once it gave back what it no longer used).
 */
class PackagingJvmTest {
    /**
     * A 1 GB ceiling (the animations' budgets assume it), and G1 giving memory back: idle collections, little kept free;
     * JavaFX's texture pool as its own (512 MB). G1's own memory as the core's: a 1 MB starting marking stack,
     * two GC threads and one concurrent (measured headless over 300 chats: 22 MB instead of 60, young pauses 8 ms at
     * the median, 14 ms at the 90th percentile). A collection asked for ({@code ui/media/FileRelease}: Windows closes a
     * disposed player's file only then) runs concurrently instead of a full one (~180 ms) that stops everything.
     */
    private static final List<String> OPTIONS = List.of("-Xmx1g", "-XX:G1PeriodicGCInterval=60000", "-XX:MinHeapFreeRatio=15",
            "-XX:MaxHeapFreeRatio=35", "-XX:MarkStackSize=1m", "-XX:ParallelGCThreads=2",
            "-XX:ConcGCThreads=1", "-XX:+ExplicitGCInvokesConcurrent");

    /**
     * The core's own launcher (UnichatCore) and options: half the ceiling, G1 with less of its own memory, C1 only,
     * nothing of JavaFX's (measured headless on a 3 700-room sync with a window: 116 MB idle instead of 150-160).
     */
    private static final String CORE_OPTIONS = "-Xmx512m -XX:G1PeriodicGCInterval=60000 -XX:MinHeapFreeRatio=15 -XX:MaxHeapFreeRatio=35"
            + " -XX:MarkStackSize=1m -XX:ParallelGCThreads=2 -XX:ConcGCThreads=1 -XX:TieredStopAtLevel=1";

    @Test
    void theCoreHasALauncherOfItsOwnWithASmallerJvm() throws IOException {
        Properties core = new Properties();
        try (var in = Files.newBufferedReader(Path.of("packaging/core-launcher.properties"))) {
            core.load(in);
        }
        assertEquals(CORE_OPTIONS, core.getProperty("java-options"));
        assertEquals("false", core.getProperty("win-shortcut"));
        assertEquals("false", core.getProperty("win-menu"));
        assertEquals("false", core.getProperty("win-console"));
        assertEquals("UnichatCore", CoreMain.LAUNCHER);
        assertTrue(Files.readString(Path.of("package.sh")).contains("--add-launcher UnichatCore=packaging/core-launcher.properties"));
        assertTrue(Files.readString(Path.of("package.ps1")).contains("\"--add-launcher\", \"UnichatCore=packaging\\core-launcher.properties\""));
        // Each package checks what jpackage made of it: the core's options in its .cfg, not the window's.
        assertTrue(Files.readString(Path.of("package.sh")).contains("core_jvm_check release/Unichat.app/Contents/app/UnichatCore.cfg"));
        assertTrue(Files.readString(Path.of("package.ps1")).contains("release\\Unichat\\app\\UnichatCore.cfg"));
    }

    /**
     * JavaFX's texture pool is never capped below its own: past {@code prism.maxvram} Metal and D3D make no texture (a
     * picture, a cached node, an effect's buffer) and draw nothing for it, without a word, until a collection frees the
     * old ones: the window's drawing cut off now and then (2026-12-20). The cap (256 MB) evicted nothing in use.
     */
    @Test
    void theWindowsTexturesAreNeverCapped() throws IOException {
        for (String script : List.of("package.sh", "package.ps1", "packaging/core-launcher.properties")) {
            assertFalse(Files.readString(Path.of(script)).contains("prism.maxvram"), script);
        }
    }

    @Test
    void theMacAndLinuxPackageGivesMemoryBack() throws IOException {
        assertEquals(OPTIONS, options("package.sh", "--java-options\\s+(\\S+?)\"?(?=\\s|$)"));
    }

    @Test
    void theWindowsPackageRunsTheSameJvm() throws IOException {
        assertEquals(OPTIONS, options("package.ps1", "\"--java-options\",\\s*\"([^\"]+)\""));
    }

    private static List<String> options(String script, String pattern) throws IOException {
        List<String> found = new ArrayList<>();
        Matcher m = Pattern.compile(pattern).matcher(Files.readString(Path.of(script)));
        while (m.find()) found.add(m.group(1));
        return found;
    }
}
