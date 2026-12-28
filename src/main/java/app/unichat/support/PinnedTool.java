package app.unichat.support;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.DoubleConsumer;
import org.jspecify.annotations.Nullable;

/**
 * A program downloaded on first use, pinned by its checksum (ffmpeg, yt-dlp, the picture protection's uv).
 * @param entry the end of the executable's path inside the archive it comes in (a zip, or else a tar.gz); null: the
 *              download is the executable
 */
public record PinnedTool(String url, long size, String sha256, @Nullable String entry) {
    /** A first run unpacks itself (yt-dlp's) or is checked by the system: slow once, never this slow. */
    private static final long CHECK_SECONDS = 60;

    /**
     * Downloads it (and takes it out of its archive) into {@code target}, which only stays if it answers {@code checkArg}
     * ("--version"). {@code what}: the download as the person reads it.
     */
    public Path install(Path target, String what, String checkArg, DoubleConsumer progress) throws IOException, InterruptedException {
        fetch(target, what, progress);
        if (!Processes.quiet(List.of(target.toString(), checkArg), null, CHECK_SECONDS).ok()) {
            Files.deleteIfExists(target);
            throw new IOException(I18n.t("video.badConverter"));
        }
        return target;
    }

    /** Downloads it (and takes it out of its archive, which goes) into {@code target}, ready to run. */
    public Path fetch(Path target, String what, DoubleConsumer progress) throws IOException, InterruptedException {
        if (entry == null) {
            Downloads.fetch(url, size, sha256, target, what, progress);
        } else {
            // The archive's kind goes by its name (Archives.extractOne): a zip, or else a tar.gz.
            Path archive = target.resolveSibling(PathParts.name(target) + "-download" + (url.endsWith(".tar.gz") ? ".tar.gz" : ".zip"));
            try {
                Downloads.fetch(url, size, sha256, archive, what, progress);
                if (!Archives.extractOne(archive, entry, target)) throw new IOException(I18n.t("download.noProgram", what));
            } finally {
                Files.deleteIfExists(archive);
            }
        }
        target.toFile().setExecutable(true);
        return target;
    }
}
