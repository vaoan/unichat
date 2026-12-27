package app.unichat.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** This program's command, run again with other arguments: {@link SelfCommand}. */
class SelfCommandTest {
    @Test
    void aJavaRunKeepsItsJvmArguments() {
        assertEquals(List.of("/usr/bin/java", "-Xmx1g", "-cp", "a.jar", "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                        "--enable-native-access=ALL-UNNAMED", "app.unichat.Launcher", "--window"),
                SelfCommand.withArguments(List.of("/usr/bin/java", "-Xmx1g", "-cp", "a.jar", "--add-opens", "java.base/java.lang=ALL-UNNAMED",
                        "--enable-native-access=ALL-UNNAMED", "app.unichat.Launcher", "--core", "--web-front"), List.of("--window")));
    }

    @Test
    void aJarRunKeepsTheJar() {
        assertEquals(List.of("C:\\jdk\\bin\\java.exe", "-Dx=1", "-jar", "unichat.jar", "--window"),
                SelfCommand.withArguments(List.of("C:\\jdk\\bin\\java.exe", "-Dx=1", "-jar", "unichat.jar", "--core"), List.of("--window")));
    }

    @Test
    void anAppLauncherTakesOnlyTheAppArguments() {
        assertEquals(List.of("/Applications/Unichat.app/Contents/MacOS/Unichat", "--window"),
                SelfCommand.withArguments(List.of("/Applications/Unichat.app/Contents/MacOS/Unichat", "--core"), List.of("--window")));
    }

    @Test
    void aPathWithSpacesStaysOneArgument() {
        List<String> c = SelfCommand.withArguments(List.of("C:\\Program Files\\Unichat\\Unichat.exe", "--core"), List.of("--window"));
        assertEquals(List.of("C:\\Program Files\\Unichat\\Unichat.exe", "--window"), c);
    }

    @Test
    void aJavaLineTheSystemDoesNotGiveIsRebuiltFromTheJvmItself() {
        // Linux gave no arguments for a long java line (CI: "Unrecognized option: --unichat-after=7372:1").
        assertEquals(List.of("-Xmx1g", "-cp", "a.jar:b.jar", "app.unichat.Launcher", "--x"),
                SelfCommand.javaLine("/usr/bin/java", List.of("-Xmx1g"), "a.jar:b.jar", "app.unichat.Launcher --x"));
        assertEquals(List.of("-jar", "unichat.jar", "--x"),
                SelfCommand.javaLine("C:\\jdk\\bin\\java.exe", List.of(), "unichat.jar", "unichat.jar --x"));
        assertEquals(List.of(), SelfCommand.javaLine("/Applications/Unichat.app/Contents/MacOS/Unichat", List.of("-Xmx1g"),
                "x.jar", "app.unichat.Launcher"), "a launcher's arguments aren't a java line's");
    }

    @TempDir Path app;

    @Test
    void anAppStartsItsOtherProgramWithThatProgramsOwnLauncher() throws IOException {
        // The core and the window are two launchers of one app, each with its JVM's options (packaging/core-launcher.properties).
        Files.createFile(app.resolve("Unichat"));
        Files.createFile(app.resolve("UnichatCore"));
        String window = app.resolve("Unichat").toString();
        String core = app.resolve("UnichatCore").toString();
        assertEquals(List.of(core, "--core"), SelfCommand.withArguments(SelfCommand.launcher(List.of(window), "UnichatCore"), List.of("--core")));
        assertEquals(List.of(window, "--window"), SelfCommand.withArguments(SelfCommand.launcher(List.of(core, "--core"), "Unichat"), List.of("--window")));
    }

    @Test
    void aWindowsLauncherIsAnExe() throws IOException {
        Files.createFile(app.resolve("UnichatCore.exe"));
        assertEquals(List.of(app.resolve("UnichatCore.exe").toString()),
                SelfCommand.launcher(List.of(app.resolve("Unichat.exe").toString()), "UnichatCore"));
    }

    @Test
    void withoutThatLauncherOrOnAJavaLineItIsThisProgramAgain() {
        // An app packaged before the second launcher, or one from sources: the same program, its own options.
        List<String> old = List.of(app.resolve("Unichat").toString(), "--x");
        assertEquals(old, SelfCommand.launcher(old, "UnichatCore"));
        List<String> java = List.of("/usr/bin/java", "-cp", "a.jar", "app.unichat.Launcher");
        assertEquals(java, SelfCommand.launcher(java, "UnichatCore"));
        assertEquals(List.of(), SelfCommand.launcher(List.of(), "UnichatCore"));
    }

    @Test
    void thisRunIsKnown() {
        List<String> self = SelfCommand.current();
        assertTrue(!self.isEmpty() && SelfCommand.java(self.getFirst()), "tests run on a java line: " + self);
    }
}
