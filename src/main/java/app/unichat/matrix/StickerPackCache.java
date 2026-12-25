package app.unichat.matrix;

import app.unichat.model.StickerPack;
import app.unichat.support.SafeFile;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Sticker sets as their bridge last gave them ({@code cache/sticker-packs/<short name>.json}): what a set is answered
 * with at once, however old, while {@link StickerPackKeeper} checks it with the bridge.
 */
final class StickerPackCache {
    private static final ObjectMapper JSON = new ObjectMapper();

    private final Path dir;

    StickerPackCache(Path dir) {
        this.dir = dir;
    }

    /** The copy kept, however old; null when none or unreadable. */
    @Nullable JsonNode any(String url) {
        Path f = file(url);
        try {
            return f == null || !Files.isRegularFile(f) ? null : JSON.readTree(f.toFile());
        } catch (IOException e) {
            System.err.println("Sticker set not read from the cache: " + e.getClass().getSimpleName());
            return null;
        }
    }

    void put(String url, JsonNode content) {
        Path f = file(url);
        if (f == null) return;
        try {
            Files.createDirectories(dir);
            SafeFile.replace(f, content.toString().getBytes(StandardCharsets.UTF_8), false);
        } catch (IOException e) {
            System.err.println("Sticker set not cached: " + e.getClass().getSimpleName());
        }
    }

    /** The set's short name names its file: {@link StickerPack#isLink} lets only letters, digits and underscores through. */
    private @Nullable Path file(String url) {
        return StickerPack.isLink(url) ? dir.resolve(url.substring(url.lastIndexOf('/') + 1) + ".json") : null;
    }
}
