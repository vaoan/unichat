package app.unichat.autosave;

import instatray.core.Tools;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** A yt-dlp of a test's own (a shell script: not on Windows), and the cookies' sources inside the test's folder. */
final class FakeYtDlp {
    /** Copies what it's given with {@code --cookies} to {@code $FAKE_OUT/.jar}. */
    static final String KEEPS_THE_JAR = """
            prev=""
            for a in "$@"; do
              if [ "$prev" = "--cookies" ]; then cp "$a" "$FAKE_OUT/.jar"; fi
              prev="$a"
            done
            """;
    /** Saves a clip into {@code $FAKE_OUT}, saying so as yt-dlp does. */
    static final String SAVES = """
            f="$FAKE_OUT/clip [abc].mp4"
            echo "[download] Destination: $f"
            printf video > "$f"
            echo "$f"
            """;

    private FakeYtDlp() { }

    /** A yt-dlp in {@code dir} that runs {@code body}, with {@code $FAKE_OUT} set to {@code out}. */
    static Tools running(Path dir, Path out, String body) throws IOException {
        Path tool = dir.resolve("yt-dlp");
        Files.writeString(tool, "#!/bin/sh\n" + body);
        Files.setPosixFilePermissions(tool, PosixFilePermissions.fromString("rwx------"));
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

    /** Downloads and the temp folder in {@code dir}, with {@code sessions}. */
    static LinkCookies.Sources sources(Path dir, Function<String, Optional<Map<String, String>>> sessions) throws IOException {
        return new LinkCookies.Sources(Files.createDirectories(dir.resolve("Downloads")), sessions,
                Files.createDirectories(dir.resolve("tmp")), Clock.systemUTC());
    }
}
