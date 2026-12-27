package app.unichat.update;

import app.unichat.support.AppVersion;
import app.unichat.support.BoundedBody;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/**
 * One question to GitHub's public API ({@code releases/latest} of a repository), for Unichat's update check and the
 * bridges': with nothing about the person, a deadline on the headers and on the body, and a cap on its size.
 */
final class GitHubLatest {
    /** A release's answer is a few KiB (its notes included); more than this isn't one. */
    static final long MAX_BYTES = 1L << 20;
    private static final Duration HEADERS = Duration.ofSeconds(15);
    private static final Duration BODY = Duration.ofSeconds(20);
    /** One for every check: each client keeps its own threads and connections. */
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build();

    private GitHubLatest() {}

    /** The latest release of {@code repo} ({@code owner/name}, checked by {@link BridgePolicy#repo}) as GitHub's API says it. */
    static URI of(String repo) {
        return URI.create("https://api.github.com/repos/" + repo + "/releases/latest");
    }

    /** GitHub's answer to {@code api}: its body, or an exception for anything but 200 or a body too big or too slow. */
    static String fetch(URI api) throws IOException, InterruptedException {
        HttpRequest req = HttpRequest.newBuilder(api).timeout(HEADERS)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .header("User-Agent", "Unichat/" + AppVersion.current())
                .GET().build();
        HttpResponse<InputStream> res = HTTP.send(req, HttpResponse.BodyHandlers.ofInputStream());
        try (InputStream in = new BoundedBody(res.body(), MAX_BYTES, BODY)) {
            if (res.statusCode() != 200) throw new IOException("HTTP " + res.statusCode());
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
