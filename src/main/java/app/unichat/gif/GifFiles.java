package app.unichat.gif;

import app.unichat.settings.Settings;
import app.unichat.support.BoundedBody;
import app.unichat.support.Folders;
import app.unichat.support.HttpClients;
import app.unichat.support.I18n;
import app.unichat.support.PublicAddresses;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.time.Instant;
import java.util.function.Predicate;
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

    /** Redirects followed at most, each hop checked as the first. */
    static final int MAX_HOPS = 5;

    /**
     * The address comes from the provider's answer (or a page), so it's a stranger's: https only, never this machine or
     * its network (each redirect checked again), at most {@link #MAX_BYTES}, within {@code timeout} for the headers and
     * again for the body.
     */
    public static Path download(String url, String ext, Duration timeout) throws IOException, InterruptedException {
        return download(URI.create(url), ext, timeout, PublicAddresses::isPublic);
    }

    static Path download(URI first, String ext, Duration timeout, Predicate<InetAddress> allowed) throws IOException, InterruptedException {
        URI uri = first;
        for (int hop = 0; hop <= MAX_HOPS; hop++) {
            check(uri, allowed);
            HttpResponse<InputStream> r = send(uri, timeout);
            java.util.Optional<String> next = r.headers().firstValue("Location");
            if (r.statusCode() < 300 || r.statusCode() >= 400 || next.isEmpty()) return save(r, ext, timeout, MAX_BYTES);
            r.body().close();
            uri = uri.resolve(next.orElseThrow());
        }
        throw new IOException(I18n.t("link.tooManyRedirects"));
    }

    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "a java.net.URI scheme is ASCII letters only (URI refuses any other), so equalsIgnoreCase can't be fooled by a look-alike; the host is then checked by its resolved addresses")
    private static void check(URI uri, Predicate<InetAddress> allowed) throws IOException {
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getHost() == null || uri.getUserInfo() != null) {
            throw new IOException(I18n.t("link.notAllowed"));
        }
        try {
            for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
                if (!allowed.test(a)) throw new IOException(I18n.t("link.addressNotAllowed"));
            }
        } catch (UnknownHostException e) {
            throw new IOException(e);
        }
    }

    /** One request, never redirected ({@link #download} checks each hop itself). */
    private static HttpResponse<InputStream> send(URI url, Duration timeout) throws IOException, InterruptedException {
        return HttpClients.Kind.LINKS.client().send(HttpRequest.newBuilder(url).timeout(timeout).build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    /** One request to {@code url}, its body saved (tests: a server on this machine, over http). */
    static Path fetch(URI url, String ext, Duration timeout, long maxBytes) throws IOException, InterruptedException {
        return save(send(url, timeout), ext, timeout, maxBytes);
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
