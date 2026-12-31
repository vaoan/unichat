package app.unichat.autosave;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The fake yt-dlp's program, the same on every system (FakeYtDlp starts it with the test's own java): it runs the steps
 * in the file its first argument names, one a line, and takes the rest as yt-dlp's arguments. It needs nothing but the
 * JDK, as it runs in a JVM of its own with only the test classes.
 * <ul>
 *   <li>{@code touch NAME}: an empty file NAME in {@code $FAKE_OUT};</li>
 *   <li>{@code keep-jar}: what it's given with {@code --cookies}, copied to {@code $FAKE_OUT/.jar};</li>
 *   <li>{@code say TEXT}, {@code warn TEXT}: a line on its output or its errors, {@code {jar}} in it the cookies'
 *       text with its tabs and line breaks ({@code \r} too) as spaces;</li>
 *   <li>{@code save NAME}: a clip NAME in {@code $FAKE_OUT}, said as yt-dlp says it (its destination, then its path);</li>
 *   <li>{@code save-by-o NAME}: the same in the folder of its {@code -o} template;</li>
 *   <li>{@code started PORT}: says "go" to the test listening on the loopback's PORT, then waits until the test lets go
 *       (or it's stopped);</li>
 *   <li>{@code exit N}: ends with N (0 once the steps are done).</li>
 * </ul>
 */
final class FakeYtDlpMain {
    private final List<String> args;
    private final Path out;
    private final PrintStream said;
    private final PrintStream warned;

    private FakeYtDlpMain(List<String> args, Path out, PrintStream said, PrintStream warned) {
        this.args = args;
        this.out = out;
        this.said = said;
        this.warned = warned;
    }

    public static void main(String[] argv) throws IOException {
        Path out = Path.of(Objects.requireNonNull(System.getenv("FAKE_OUT"), "FAKE_OUT"));
        FakeYtDlpMain fake = new FakeYtDlpMain(Arrays.asList(argv).subList(1, argv.length), out, System.out, System.err);
        for (String step : Files.readAllLines(Path.of(argv[0]), StandardCharsets.UTF_8)) {
            int space = step.indexOf(' ');
            String what = space < 0 ? step : step.substring(0, space);
            String rest = space < 0 ? "" : step.substring(space + 1);
            if ("exit".equals(what)) System.exit(number(rest));
            fake.run(what, rest);
        }
    }

    /** A step's number (an exit code, a port); a step written wrong says so. */
    private static int number(String text) {
        try {
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("not a number in a step: " + text, e);
        }
    }

    /** A line in UTF-8, as yt-dlp prints with Unichat's environment, whatever this system's own encoding. */
    private static void line(PrintStream to, String text) {
        to.writeBytes((text + "\n").getBytes(StandardCharsets.UTF_8));
        to.flush();
    }

    private void run(String what, String rest) throws IOException {
        switch (what) {
            case "touch" -> Files.writeString(out.resolve(rest), "");
            case "keep-jar" -> {
                String jar = after("--cookies");
                if (jar != null) Files.copy(Path.of(jar), out.resolve(".jar"));
            }
            case "say" -> line(said, withJar(rest));
            case "warn" -> line(warned, withJar(rest));
            case "save" -> save(out.resolve(rest));
            case "save-by-o" -> {
                String template = Objects.requireNonNull(after("-o"), "-o");
                save(Path.of(template.substring(0, template.lastIndexOf('/'))).resolve(rest));
            }
            case "started" -> started(number(rest));
            case "" -> { }
            default -> throw new IllegalArgumentException("no such step: " + what);
        }
    }

    /** The argument after {@code option}, or null without it. */
    private @Nullable String after(String option) {
        int at = args.indexOf(option);
        return at < 0 || at + 1 >= args.size() ? null : args.get(at + 1);
    }

    private String withJar(String text) throws IOException {
        if (!text.contains("{jar}")) return text;
        // Every line break, Windows' \r too: the engine splits what a tool says at a \r as well (gallery-dl's progress).
        String jar = Files.readString(out.resolve(".jar"), StandardCharsets.UTF_8).replaceAll("[\t\r\n]", " ");
        return text.replace("{jar}", jar);
    }

    private void save(Path clip) throws IOException {
        line(said, "[download] Destination: " + clip);
        Files.writeString(clip, "video");
        line(said, clip.toString());
    }

    @SuppressFBWarnings(value = "UNENCRYPTED_SOCKET", justification = "the loopback, to the test that started it; nothing but \"go\" goes over it")
    private static void started(int port) throws IOException {
        try (Socket test = new Socket(InetAddress.getLoopbackAddress(), port);
             OutputStream go = test.getOutputStream();
             InputStream until = test.getInputStream()) {
            go.write("go\n".getBytes(StandardCharsets.UTF_8));
            go.flush();
            until.transferTo(OutputStream.nullOutputStream()); // until the test closes its end, or this is stopped
        }
    }
}
