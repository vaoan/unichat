package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;

/** Building HTTP requests. */
public final class Requests {
    private Requests() {}

    /**
     * A request to {@code uri}. Over plain http it asks for HTTP/1.1: the JDK's client otherwise offers to move to
     * HTTP/2 on every request ("Upgrade: h2c"), and tuwunel on Windows then never reads the request's body (a POST waits
     * 75 s and is refused). Over https the version is agreed while connecting, so it's left to the client.
     */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "a URI's scheme is ASCII letters; it only tells plain http from the rest")
    public static HttpRequest.Builder to(URI uri) {
        HttpRequest.Builder b = HttpRequest.newBuilder(uri); // lesson-ok: plain-http-request the one place that builds them
        return "http".equalsIgnoreCase(uri.getScheme()) ? b.version(HttpClient.Version.HTTP_1_1) : b;
    }
}
