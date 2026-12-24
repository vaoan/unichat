package app.unichat.support;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledOnOs;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The computer's voice, without ever speaking: the text's way to a command, not the command itself. */
class SpeechTest {
    @TempDir Path dir;

    /** A chat's text reaches the voice on stdin, never as an argument: a stranger's words can't become options. */
    @Test
    @DisabledOnOs(OS.WINDOWS)
    void theTextGoesOnStdin() throws Exception {
        Path heard = dir.resolve("heard");
        assertTrue(Speech.speak(List.of("sh", "-c", "cat > \"$0\"", heard.toString()), "--hola; rm -rf /"));
        assertEquals("--hola; rm -rf /", Files.readString(heard, StandardCharsets.UTF_8));
    }

    @Test
    void noVoiceIsOneLogLineNotAFailure() {
        assertFalse(Speech.speak(List.of(dir.resolve("no-such-voice").toString()), "hola"));
    }

    @Test
    void aLongTextIsCutAt400() {
        assertEquals(400, Speech.clip("a".repeat(1000)).length());
        assertEquals("hola", Speech.clip("hola"));
    }

    @Test
    void nothingToSayIsNothingStarted() {
        Speech.say("   "); // returns before queueing: nothing to wait for, nothing spoken
        assertEquals("", Speech.clip(""));
    }

    @Test
    @EnabledOnOs(OS.MAC)
    void aMacSpeaksWithSayFromStdin() {
        assertEquals(List.of("say", "-f", "-"), Speech.command());
    }

    @Test
    void windowsAndLinuxSpeakWithTheirOwnVoiceFromStdin() {
        List<String> windows = OsAs.on("Windows 11", Speech::command);
        assertEquals("powershell", windows.getFirst());
        assertTrue(windows.getLast().contains("[Console]::In.ReadToEnd()"), "the text comes on stdin, never as an argument");
        assertEquals(List.of("say", "-f", "-"), OsAs.on("Mac OS X", Speech::command));
        List<String> linux = OsAs.on("Linux", Speech::command);
        assertEquals(List.of("sh", "-c"), linux.subList(0, 2));
        assertTrue(linux.getLast().contains("espeak --stdin"));
    }
}
