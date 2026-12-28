package app.unichat.wire;

import app.unichat.model.MimeTypes;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The files the core shows a window, by handle: a window that isn't on this computer's disk (a browser) never sees a
 * path, only an id it fetches at {@code GET /file/<id>} and gives back to name the file. Each window's handles are its
 * own, at most {@link WireServer.Limits#files} (the least recently used goes first), each forgotten
 * {@link WireServer.Limits#fileLife} after its last use, and all of them when the window goes.
 */
final class FileHandles {
    private static final SecureRandom RANDOM = new SecureRandom();
    /** The types a browser may show inline (the names' table is {@link MimeTypes}): never a page, an SVG or a script. */
    private static final Set<String> SHOWN = Set.of("image/jpeg", "image/png", "image/gif", "image/webp", "image/avif",
            "video/mp4", "video/webm", "video/quicktime", "audio/ogg", "audio/mpeg", "audio/mp4", "audio/wav");

    /** A file a handle names, and its type. */
    record Opened(Path path, String type) {}

    private record Entry(Path path, Instant used) {}

    private final Map<String, Map<String, Entry>> windows = new ConcurrentHashMap<>();
    private final int limit;
    private final Duration life;
    private final Clock clock;

    FileHandles(int limit, Duration life, Clock clock) {
        this.limit = limit;
        this.life = life;
        this.clock = clock;
    }

    /** A handle to {@code path} for {@code window}: the one it has already, or a new one. */
    String handle(String window, Path path) {
        Path file = path.toAbsolutePath().normalize();
        Map<String, Entry> mine = windows.computeIfAbsent(window, w -> new LinkedHashMap<>(16, 0.75f, true));
        synchronized (mine) {
            String known = null;
            for (Map.Entry<String, Entry> e : mine.entrySet()) {
                if (e.getValue().path().equals(file)) {
                    known = e.getKey();
                    break;
                }
            }
            if (known != null) {
                mine.put(known, new Entry(file, clock.instant())); // used: the newest now
                return known;
            }
            String id = id();
            mine.put(id, new Entry(file, clock.instant()));
            Iterator<String> oldest = mine.keySet().iterator();
            while (mine.size() > limit && oldest.hasNext()) {
                oldest.next();
                oldest.remove();
            }
            return id;
        }
    }

    /** The file {@code id} names for {@code window}, or null: another window's, expired, or made up. */
    @Nullable Opened open(String window, String id) {
        Map<String, Entry> mine = windows.get(window);
        if (mine == null) return null;
        synchronized (mine) {
            Entry e = mine.get(id);
            if (e == null) return null;
            Instant now = clock.instant();
            if (e.used().plus(life).isBefore(now)) {
                mine.remove(id);
                return null;
            }
            mine.put(id, new Entry(e.path(), now));
            return new Opened(e.path(), type(e.path()));
        }
    }

    /** The window went: its handles go with it. */
    void gone(String window) {
        windows.remove(window);
    }

    private static String id() {
        byte[] b = new byte[16];
        RANDOM.nextBytes(b);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b);
    }

    /**
     * What a browser may show of the file: a picture, a video or a sound, by its name, else the system's guess of one;
     * anything else (a page, an SVG, a script: a stranger's, which would run from the core's address) is plain bytes.
     */
    static String type(Path file) {
        Path name = file.getFileName();
        String byName = name == null ? null : MimeTypes.ofFileName(name.toString());
        if (byName != null && SHOWN.contains(byName)) return byName;
        try {
            String probed = Files.probeContentType(file);
            if (probed != null && SHOWN.contains(probed)) return probed;
        } catch (IOException e) {
            // plain bytes, then
        }
        return FileServing.BYTES;
    }
}
