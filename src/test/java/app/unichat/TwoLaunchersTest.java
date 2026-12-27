package app.unichat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The installed app's core and window are two launchers, each with its own JVM's options (the core a smaller heap and no
 * JavaFX's, packaging/core-launcher.properties): the window's start runs the core's launcher, the core runs the window's.
 */
class TwoLaunchersTest {
    @TempDir Path macOs;

    @Test
    void eachProgramStartsTheOtherWithItsOwnLauncher() throws IOException {
        Path window = Files.createFile(macOs.resolve("Unichat"));
        Path core = Files.createFile(macOs.resolve("UnichatCore"));
        assertEquals(List.of(core.toString(), "--core"), CoreStart.coreCommand(List.of(window.toString())));
        assertEquals(List.of(window.toString(), "--window"), CoreMain.windowCommand(List.of(core.toString(), "--core")));
    }

    @Test
    void fromSourcesBothAreTheSameJavaLine() {
        List<String> java = List.of("/usr/bin/java", "-cp", "a.jar", "app.unichat.Launcher");
        assertEquals(List.of("/usr/bin/java", "-cp", "a.jar", "app.unichat.Launcher", "--core"), CoreStart.coreCommand(java));
        assertEquals(List.of("/usr/bin/java", "-cp", "a.jar", "app.unichat.Launcher", "--window"), CoreMain.windowCommand(java));
    }
}
