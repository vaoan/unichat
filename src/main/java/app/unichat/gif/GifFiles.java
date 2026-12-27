package app.unichat.gif;

import app.unichat.settings.Settings;
import app.unichat.support.BoundedBody;
import app.unichat.support.CheckedFetch;
import app.unichat.support.Folders;
import app.unichat.support.HttpClients;
import app.unichat.support.PublicAddresses;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Turning a provider's GIF into something to send and keep: the library item (with the small GIF preview, since
 * the sent file is usually an mp4 that JavaFX can't show) and the downloaded file, kept in {@code gif-cache/} in
 * the data folder and pruned after a day (a crash can't leave them behind in the system temp folder).
 */
public final class GifFiles {
    public static final Duration TIMEOUT = Duration.ofSeconds(30);

    private GifFiles() {}

    public static final long MAX_BYTES = 20L * 1024 * 1024;

    /**
     * The address comes from the provider's answer (or a page), so it's a stranger's: https only, never this machine or
     * its network (each redirect checked again, {@link CheckedFetch}), at most {@link #MAX_BYTES}, within {@code timeout}
     * for the headers and again for the body.
     */
    public static Path download(String url, String ext, Duration timeout) throws IOException, InterruptedException {
        CheckedFetch.Answer a = CheckedFetch.open(URI.create(url), Set.of("https"), PublicAddresses::isPublic, uri -> request(uri, timeout));
        return save(a.response(), ext, timeout, MAX_BYTES);
    }

    private static HttpRequest request(URI url, Duration timeout) {
        return HttpRequest.newBuilder(url).timeout(timeout).build();
    }

    /** One request to {@code url}, its body saved (tests: a server on this machine, over http). */
    static Path fetch(URI url, String ext, Duration timeout, long maxBytes) throws IOException, InterruptedException {
        return save(HttpClients.Kind.LINKS.client().send(request(url, timeout), HttpResponse.BodyHandlers.ofInputStream()), ext, timeout, maxBytes);
    }

    @SuppressFBWarnings(value = "PATH_TRAVERSAL_IN", justification = "a temp file in our own folder with a fixed prefix and a suffix of ours (.gif or .mp4, GifGrid); Files.createTempFile also refuses a suffix with a separator")
    private static Path save(HttpResponse<InputStream> r, String ext, Duration timeout, long maxBytes) throws IOException {
        try (InputStream in = new BoundedBody(r.body(), maxBytes, timeout)) {
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
            Path dir = Settings.dataDir().resolve("gif-cache");
            Files.createDirectories(dir);
            prune(dir);
            Path f = Files.createTempFile(dir, "gif", ext);
            try {
                Files.copy(in, f, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                Files.deleteIfExists(f);
                throw e;
            }
            return f;
        }
    }

    private static void prune(Path dir) {
        Instant old = Instant.now().minus(Duration.ofDays(1));
        try (Stream<Path> files = Files.list(dir)) {
            files.filter(f -> {
                try {
                    return Files.getLastModifiedTime(f).toInstant().isBefore(old);
                } catch (IOException e) {
                    return false;
                }
            }).forEach(Folders::deleteQuietly);
        } catch (IOException ignored) {
            // Nothing to prune.
        }
    }
}
