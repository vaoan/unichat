package app.unichat.video;

import app.unichat.support.BundledTools;
import app.unichat.support.Os;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * gallery-dl, for the sites yt-dlp doesn't download (Pixiv, FANBOX, Misskey…), when the person has it: Unichat doesn't
 * install it (it's Python). Homebrew's, the PATH's, or the one InstaTray installs on Windows. Null when there's none:
 * those links then say gallery-dl is missing.
 */
public final class GalleryDl {
    private static final String EXE = Os.windows() ? "gallery-dl.exe" : "gallery-dl";

    private GalleryDl() {}

    /** {@code -Dunichat.galleryDl} is the only one considered when set. */
    public static @Nullable Path find() {
        String forced = System.getProperty("unichat.galleryDl");
        if (forced != null) return Files.isExecutable(Path.of(forced)) ? Path.of(forced) : null;
        return BundledTools.installed(EXE, places());
    }

    /** Where gallery-dl may be besides the PATH and the usual folders: InstaTray's own on Windows. */
    static List<Path> places() {
        String local = System.getenv("LOCALAPPDATA");
        return local == null ? List.of() : List.of(Path.of(local, "InstaTray", "tools", "Scripts"));
    }
}
