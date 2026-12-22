package app.unichat.support;

import org.junit.jupiter.api.Test;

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

    @Test
    void thisRunIsKnown() {
        List<String> self = SelfCommand.current();
        assertTrue(!self.isEmpty() && SelfCommand.java(self.getFirst()), "tests run on a java line: " + self);
    }
}
