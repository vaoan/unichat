package app.unichat.autosave;

import app.unichat.support.Os;
import instatray.core.Tools;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * A yt-dlp of a test's own, on every system: {@link FakeYtDlpMain} run by the test's own java, through a launcher the
 * engine starts as it starts yt-dlp ({@code yt-dlp.cmd} on Windows, a shell script elsewhere). And the cookies' sources
 * inside the test's folder.
 */
final class FakeYtDlp {
    /** Copies what it's given with {@code --cookies} to {@code $FAKE_OUT/.jar}. */
    static final String KEEPS_THE_JAR = "keep-jar";
    /** Saves a clip into {@code $FAKE_OUT}, saying so as yt-dlp does. */
    static final String SAVES = "save clip [abc].mp4";
    /** A JVM's options from the environment: the fake's JVM never takes the test's (its "Picked up …" line would be output). */
    private static final List<String> JVM_OPTIONS = List.of("JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS");

    private FakeYtDlp() { }

    /** A yt-dlp in {@code dir} that runs {@code steps} ({@link FakeYtDlpMain}'s), with {@code $FAKE_OUT} set to {@code out}. */
    static Tools running(Path dir, Path out, String... steps) throws IOException {
        Path script = Files.write(dir.resolve("yt-dlp.steps"), List.of(steps));
        Path tool = Os.windows() ? cmd(dir.resolve("yt-dlp.cmd"), script) : sh(dir.resolve("yt-dlp"), script);
        return new Tools() {
            @Override public String ytDlp() { return tool.toString(); }
            @Override public @Nullable String galleryDl() { return null; }
            @Override public @Nullable String ffmpeg() { return null; }
            @Override public Map<String, String> environment() {
                Map<String, String> env = new HashMap<>(Tools.super.environment());
                env.put("FAKE_OUT", out.toString());
                return env;
            }
        };
    }

    private static Path sh(Path tool, Path script) throws IOException {
        Files.writeString(tool, "#!/bin/sh\nunset " + String.join(" ", JVM_OPTIONS) + "\nexec " + String.join(" ",
                List.of(quoted(java(), '\''), "-cp", quoted(classes(), '\''), FakeYtDlpMain.class.getName(), quoted(script.toString(), '\''))) + " \"$@\"\n");
        Files.setPosixFilePermissions(tool, PosixFilePermissions.fromString("rwx------"));
        return tool;
    }

    /** {@code %*} hands java the arguments as the engine wrote them, quotes and all. */
    private static Path cmd(Path tool, Path script) throws IOException {
        StringBuilder text = new StringBuilder();
        for (String option : JVM_OPTIONS) text.append("@set ").append(option).append("=\r\n");
        text.append('@').append(String.join(" ", List.of(quoted(java(), '"'), "-cp", quoted(classes(), '"'), FakeYtDlpMain.class.getName(),
                quoted(script.toString(), '"')))).append(" %*\r\n");
        Files.writeString(tool, text);
        return tool;
    }

    private static String quoted(String s, char quote) {
        if (s.indexOf(quote) >= 0 || s.indexOf('%') >= 0) throw new IllegalArgumentException("can't be quoted for the launcher: " + s);
        return quote + s + quote;
    }

    /** The test's own java. */
    private static String java() {
        return Path.of(System.getProperty("java.home"), "bin", Os.windows() ? "java.exe" : "java").toString();
    }

    /** Where the test classes are: the fake needs only its own. */
    private static String classes() {
        try {
            return Path.of(FakeYtDlpMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * When the sessions' cookies are written, fixed: each jar line says when it expires in seconds, and a {@code {jar}}
     * said back in a failure made the engine read a "404" in that number as a link gone, now and then.
     */
    static final Instant NOW = Instant.parse("2026-12-30T12:00:00Z");

    /** Downloads and the temp folder in {@code dir}, with {@code sessions}, at {@link #NOW}. */
    static LinkCookies.Sources sources(Path dir, Function<String, Optional<Map<String, String>>> sessions) throws IOException {
        return sources(dir, sessions, NOW);
    }

    /** Downloads and the temp folder in {@code dir}, with {@code sessions}, at {@code now}. */
    static LinkCookies.Sources sources(Path dir, Function<String, Optional<Map<String, String>>> sessions, Instant now) throws IOException {
        return new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), sessions,
                Files.createDirectories(dir.resolve("tmp")), Clock.fixed(now, ZoneOffset.UTC));
    }
}
