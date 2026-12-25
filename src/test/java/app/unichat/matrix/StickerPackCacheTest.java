package app.unichat.matrix;

import app.unichat.Present;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A set is kept as the bridge last gave it and read back however old; the last answer replaces it. */
class StickerPackCacheTest {
    @TempDir Path dir;

    @Test
    void aSetIsKeptAndReadBackHoweverOldUntilReplaced() throws Exception {
        StickerPackCache cache = new StickerPackCache(dir);
        String url = "https://t.me/addstickers/gatitos";
        assertNull(cache.any(url));
        cache.put(url, new ObjectMapper().readTree("{\"images\":{}}"));
        Files.setLastModifiedTime(dir.resolve("gatitos.json"), FileTime.from(Instant.now().minus(400, ChronoUnit.DAYS)));
        assertEquals("{\"images\":{}}", Present.of(cache.any(url)).toString(), "a copy of any age is answered");
        cache.put(url, new ObjectMapper().readTree("{\"images\":{\"a\":{}}}"));
        assertEquals("{\"images\":{\"a\":{}}}", Present.of(cache.any(url)).toString(), "the last answer replaces it");
        assertNull(cache.any("https://t.me/addstickers/otro"));
    }
}
