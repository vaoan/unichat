package app.unichat.ui.media;

import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Map;

/**
 * Where each sticker's file was, as the core told it: a row built again looks for its frames still playing at once,
 * also when the core's answer comes later (over the wire). The last few hundred, on the FX thread and the core's.
 */
final class StickerFiles {
    private static final int KEPT = 512;
    private static final Map<String, Path> FILES = app.unichat.support.BoundedMap.byUse(KEPT);

    private StickerFiles() {}

    static synchronized @Nullable Path get(String url) { return FILES.get(url); }

    static synchronized void put(String url, Path file) { FILES.put(url, file); }
}
