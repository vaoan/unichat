package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Reads text aloud with the OS speech engine: SAPI via PowerShell on Windows, {@code say} on macOS,
 * {@code spd-say}/{@code espeak} on Linux. Text always goes through stdin, never the command line,
 * so message content cannot inject arguments. Utterances are queued, one at a time.
 */
public final class Speech {
    private static final ExecutorService QUEUE = Executors.newSingleThreadExecutor(Threads.daemon("speaker"));

    /** What speaks: the system's voice, one text at a time. */
    private static volatile Consumer<String> speaker = Speech::queued; // a seam tests swap

    private Speech() {}

    public static void say(String text) {
        if (text == null || text.isBlank()) return;
        speaker.accept(clip(text));
    }

    /** Speaks with {@code v} from now instead of the system's voice (tests: nothing is heard on the computer). */
    public static void speakWith(Consumer<String> v) { speaker = v; }

    /** The system's voice again. */
    public static void systemVoice() { speaker = Speech::queued; }

    private static void queued(String clean) {
        var _ = QUEUE.submit(() -> speakNow(clean));
    }

    /** What is said of a long text: its first 400 characters. */
    static String clip(String text) {
        return text.length() > 400 ? text.substring(0, 400) : text;
    }

    static List<String> command() {
        if (Os.windows()) {
            return List.of("powershell", "-NoProfile", "-NonInteractive", "-Command",
                    "[Console]::InputEncoding = [Text.Encoding]::UTF8; "
                            + "Add-Type -AssemblyName System.Speech; "
                            + "$s = New-Object System.Speech.Synthesis.SpeechSynthesizer; "
                            + "$s.Speak([Console]::In.ReadToEnd())");
        }
        if (Os.mac()) return List.of("say", "-f", "-");
        return List.of("sh", "-c", "if command -v spd-say >/dev/null; then spd-say -e; else espeak --stdin; fi");
    }

    private static void speakNow(String text) {
        speak(command(), text);
    }

    /** Runs {@code voice} with the text on its stdin and waits for it; false (and one log line) when it can't. */
    @SuppressFBWarnings(value = "COMMAND_INJECTION", justification = "a fixed command (say, spd-say or espeak); the text goes on stdin, never in an argument")
    static boolean speak(List<String> voice, String text) {
        try {
            Process p = new ProcessBuilder(voice).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
            try (OutputStream in = p.getOutputStream()) {
                in.write(text.getBytes(StandardCharsets.UTF_8));
            }
            return p.waitFor() == 0;
        } catch (Exception e) {
            System.err.println("Speech not available: " + e);
            return false;
        }
    }
}
