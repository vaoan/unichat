package app.unichat.matrix;

import app.unichat.settings.Settings;
import app.unichat.support.Hashes;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

/**
 * Where the favourites' own copies are kept and how each is named ({@link SavedMedia}), for the cloud to carry them to the
 * person's other computers: a copy that came is marked so it's sent as a copy, its address being another server's.
 */
public final class FavouriteCopies {
    /** A copy's name: its favourite's {@link #name} and the file's own extension. */
    private static final Pattern COPY = Pattern.compile("([0-9a-f]{64})(\\.[a-z0-9]{1,8})?");

    private FavouriteCopies() {}

    /** The folder of the copies, in the data folder beside the list that names them. */
    public static Path folder() {
        return Settings.dataDir().resolve("media-library");
    }

    /** The name of {@code url}'s copy, before its extension. */
    public static String name(String url) {
        return Hashes.sha256(MediaDownloader.cacheKey(url, 0, 0));
    }

    /** The copy {@code file} in {@code folder} came from another computer: marked so ({@link SavedMedia#ELSEWHERE}). */
    public static void arrived(Path folder, String file) {
        var m = COPY.matcher(file);
        if (!m.matches()) return;
        try {
            Files.writeString(folder.resolve(m.group(1) + SavedMedia.ELSEWHERE), "");
        } catch (IOException e) {
            System.err.println("Could not mark a favourite's copy from another computer: " + e.getClass().getSimpleName());
        }
    }
}
