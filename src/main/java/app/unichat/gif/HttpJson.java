package app.unichat.gif;

import app.unichat.support.HttpClients;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/** GET + JSON for the provider adapters. */
final class HttpJson {
    private static final ObjectMapper JSON = new ObjectMapper();

    private HttpJson() {}

    /** A page of results is a few kilobytes: an answer past this, or slower than {@link #BODY}, is cut off. */
    static final long MAX_BYTES = 2L << 20;
    private static final Duration BODY = Duration.ofSeconds(10);

    static JsonNode get(String url) throws IOException, InterruptedException {
        HttpResponse<java.io.InputStream> r = HttpClients.Kind.WEB.client().send(
                HttpRequest.newBuilder(URI.create(url)).timeout(Duration.ofSeconds(8)).build(), HttpResponse.BodyHandlers.ofInputStream());
        try (java.io.InputStream in = new app.unichat.support.BoundedBody(r.body(), MAX_BYTES, BODY)) {
            if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
            return JSON.readTree(in);
        }
    }


    static @Nullable String text(@Nullable JsonNode n) {
        return n == null || n.isMissingNode() || n.isNull() || n.asText().isEmpty() ? null : n.asText();
    }
}
