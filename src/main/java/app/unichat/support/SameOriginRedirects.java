package app.unichat.support;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Redirects followed by hand for requests that are signed or carry a body, on a client that never follows them itself
 * ({@link HttpClients.Kind#SIGNED}, {@link HttpClients.Kind#MATRIX}). The JDK's own following drops the credentials on
 * the way to another origin but still sends there the same PUT or POST, its body with it, and the caller reads that
 * origin's 2xx as its own. Here: a GET or HEAD follows any redirect, within its origin with everything, to another
 * (media kept elsewhere) with only {@link #HARMLESS} headers; a write follows only a 307 or 308 within its origin, as it
 * was; anything else stops at the redirect, which is the answer. Never to plain http from https, never more than
 * {@link #HOPS} hops.
 */
public final class SameOriginRedirects {
    /** As many hops as the JDK's own following takes. */
    static final int HOPS = 5;
    private static final Set<Integer> REDIRECTS = Set.of(301, 302, 303, 307, 308);
    /** What a request may take to another origin: what any page may see, never its credentials nor what it names (a path). */
    private static final Set<String> HARMLESS = Set.of("accept", "accept-language", "user-agent", "range");

    private SameOriginRedirects() {}

    /**
     * {@code client.send(request, handler)}, its redirects followed as above. A redirect followed is never read by
     * {@code handler}; the one not followed is the answer, read by it.
     */
    public static <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler)
            throws IOException, InterruptedException {
        HttpRequest at = request;
        for (int hop = 0; ; hop++) {
            HttpRequest asked = at;
            boolean last = hop == HOPS;
            java.util.concurrent.atomic.AtomicReference<@Nullable HttpRequest> next = new java.util.concurrent.atomic.AtomicReference<>();
            HttpResponse<T> r = client.send(asked, info -> {
                HttpRequest then = last ? null : next(asked, info.statusCode(), info.headers().firstValue("Location"));
                next.set(then);
                return then == null ? handler.apply(info) : discarded();
            });
            HttpRequest then = next.get();
            if (then == null) return r;
            at = then;
        }
    }

    /** A followed redirect's body, read by nobody; its answer is never handed out. */
    @SuppressWarnings("unchecked") // its answer is null and never read, whatever T the caller asked for
    private static <T> HttpResponse.BodySubscriber<T> discarded() {
        return (HttpResponse.BodySubscriber<T>) (HttpResponse.BodySubscriber<?>) HttpResponse.BodySubscribers.discarding();
    }

    /** The request a redirect leads to, or null when it isn't one or it isn't followed. */
    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "schemes and hosts java.net.URI parsed are ASCII: a host with any other letter (the Kelvin sign) has no host and is refused first")
    static @Nullable HttpRequest next(HttpRequest asked, int status, Optional<String> location) {
        if (!REDIRECTS.contains(status) || location.isEmpty()) return null;
        URI to;
        try {
            to = asked.uri().resolve(location.orElseThrow().strip());
        } catch (IllegalArgumentException e) {
            return null; // an address that isn't one leads nowhere
        }
        String scheme = to.getScheme() == null ? "" : to.getScheme().toLowerCase(Locale.ROOT);
        if ((!scheme.equals("http") && !scheme.equals("https")) || to.getHost() == null) return null;
        if (scheme.equals("http") && "https".equalsIgnoreCase(asked.uri().getScheme())) return null;
        boolean reads = asked.method().equals("GET") || asked.method().equals("HEAD");
        boolean same = sameOrigin(asked.uri(), to);
        // A write follows only its own origin's 307 or 308, as it was: any other redirect would judge it by another page.
        if (!reads && !(same && (status == 307 || status == 308))) return null;
        return HttpRequest.newBuilder(asked, (name, value) -> same || HARMLESS.contains(name.toLowerCase(Locale.ROOT))).uri(to).build(); // lesson-ok: plain-http-request a copy keeps its version (https never goes to http)
    }

    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "schemes and hosts java.net.URI parsed are ASCII: a host with any other letter (the Kelvin sign) has no host and is refused first")
    private static boolean sameOrigin(URI a, URI b) {
        return a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost().equalsIgnoreCase(b.getHost()) && port(a) == port(b);
    }

    @SuppressFBWarnings(value = "IMPROPER_UNICODE", justification = "schemes and hosts java.net.URI parsed are ASCII: a host with any other letter (the Kelvin sign) has no host and is refused first")
    private static int port(URI u) {
        if (u.getPort() != -1) return u.getPort();
        return "https".equalsIgnoreCase(u.getScheme()) ? 443 : 80;
    }
}
