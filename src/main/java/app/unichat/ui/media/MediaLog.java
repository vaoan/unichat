package app.unichat.ui.media;

import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * Media that couldn't be shown, said in the log: where, why, the file's kind (its extension) and how long it had been
 * going; never its path or name, which a stranger chose. The video players and the moving pictures failed on Windows
 * without a word in the log.
 */
final class MediaLog {
    /** Where the lines go (tests read them). */
    private static volatile Consumer<String> out = System.err::println;

    /** Lines go to {@code to} from now on (tests). */
    static void sendTo(Consumer<String> to) { out = to; }

    private MediaLog() {}

    /** {@code what} (a player, a moving picture) failed {@code where} because of {@code why}; {@code next} is what comes of it. */
    static void failed(String where, String why, @Nullable Path file, long sinceNanos, String next) {
        long ms = Math.max(0, (System.nanoTime() - sinceNanos) / 1_000_000);
        out.accept("Media not shown (" + where + "): " + why + ", " + extension(file) + ", after " + ms + " ms; " + next);
    }

    /** {@code file}'s extension, lower case, or "no extension": all that's said of it. */
    static String extension(@Nullable Path file) {
        if (file == null) return "no file";
        String name = PathParts.name(file);
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot).toLowerCase(Locale.ROOT) : "";
        // A stranger's extension is still theirs: only a short, plain one is told.
        return ext.matches("\\.[a-z0-9]{1,5}") ? ext : "no extension";
    }
}
