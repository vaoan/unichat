package app.unichat.autosave;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A reel the bridge gave only as its picture and a link opened Instagram: its video is fetched by the engine that
 * saves links and played in Unichat. Fetched once into the media cache; the engine's own folder never stays behind.
 */
class LinkVideoTest {
    private static final String REEL = "https://www.instagram.com/reel/DZgKharlUlu/?id=3918177952668";

    @TempDir Path cache;

    @Test
    void theVideoIsFetchedOnceAndKeptInTheMediaCache() throws Exception {
        AtomicInteger fetched = new AtomicInteger();
        LinkVideo.Fetch engine = (url, dir) -> {
            fetched.incrementAndGet();
            Files.writeString(dir.resolve("reel [tag].mp4"), "video");
            Files.writeString(dir.resolve(".reel [tag].mp4.part"), "half"); // what the engine leaves while it works
            return null;
        };
        Path video = LinkVideo.fetch(REEL, cache, engine);
        assertEquals(cache, video.getParent(), "a file of the media cache, trimmed with the rest");
        assertTrue(video.getFileName().toString().endsWith(".mp4"));
        assertEquals("video", Files.readString(video));
        assertEquals(video, LinkVideo.fetch(REEL, cache, engine), "the second time it's there already");
        assertEquals(1, fetched.get());
        try (var left = Files.list(cache)) {
            assertEquals(1, left.count(), "only the video: the engine's folder is gone");
        }
    }

    @Test
    @org.junit.jupiter.api.condition.DisabledOnOs(org.junit.jupiter.api.condition.OS.WINDOWS) // the fake tool is a shell script
    void aReelIsPlayedWithInstagramsSessionAndItsFileIsGoneAfter(@TempDir Path work) throws Exception {
        Path jar = Files.createDirectories(work.resolve("seen"));
        instatray.core.Tools tools = FakeYtDlp.running(work, jar, FakeYtDlp.KEEPS_THE_JAR + """
                p=""
                for a in "$@"; do
                  if [ "$p" = "-o" ]; then case "$a" in */*) out="$(dirname "$a")/reel [reel].mp4";; esac; fi
                  p="$a"
                done
                printf video > "$out"
                echo "[download] Destination: $out"
                echo "$out"
                """);
        LinkCookies.Sources from = FakeYtDlp.sources(work, LinkCookiesTest::bothSignedIn);
        Path video = LinkVideo.fetch(REEL, cache, LinkVideo.saving(() -> tools, from));
        assertEquals("video", Files.readString(video));
        assertTrue(Files.readString(jar.resolve(".jar")).contains(LinkCookiesTest.IG_SECRET), "yt-dlp had Instagram's session");
        try (var left = Files.list(from.temp())) {
            assertFalse(left.findAny().isPresent(), "the session's file is gone");
        }
    }

    @Test
    void whyItFailedIsTheErrorAndNothingStays() throws Exception {
        LinkVideo.Fetch refused = (url, dir) -> Failure.forGood("Instagram pide iniciar sesión");
        IOException e = assertThrows(IOException.class, () -> LinkVideo.fetch(REEL, cache, refused));
        assertEquals("Instagram pide iniciar sesión", e.getMessage());
        LinkVideo.Fetch nothing = (url, dir) -> null; // "done", yet no video
        assertThrows(IOException.class, () -> LinkVideo.fetch(REEL, cache, nothing));
        try (var left = Files.list(cache)) {
            assertFalse(left.findAny().isPresent());
        }
    }
}
