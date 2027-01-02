package app.unichat.video;

import app.unichat.support.BundledTools;
import app.unichat.support.Os;

import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * deno, the JavaScript runtime yt-dlp needs for YouTube's challenges, when the person has it: Unichat doesn't install
 * it. yt-dlp looks for it only on the PATH it's given, which a Mac app opened from Finder doesn't share with the shell:
 * the PATH's, the usual folders', or deno's own installer's ({@code ~/.deno/bin}). Null when there's none.
 */
public final class Deno {
    private static final String EXE = Os.windows() ? "deno.exe" : "deno";

    private Deno() {}

    /** {@code -Dunichat.deno} is the only one considered when set. */
    public static @Nullable Path find() {
        return BundledTools.installed("unichat.deno", EXE, places());
    }

    /**
     * Where deno may be besides the PATH and the usual folders: where its installer puts it, and on Windows winget's
     * links (the PATH they're added to reaches only what starts afterwards).
     */
    static List<Path> places() {
        Path own = Path.of(System.getProperty("user.home"), ".deno", "bin");
        String local = System.getenv("LOCALAPPDATA");
        return !Os.windows() || local == null ? List.of(own) : List.of(own, Path.of(local, "Microsoft", "WinGet", "Links"));
    }
}
