package app.unichat.support;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.UnknownHostException;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * A GET to an address a stranger named (a link in a message, a GIF's file): redirects followed by hand, each hop's scheme,
 * user info and resolved addresses checked before anything is sent to it ({@link PublicAddresses}), at most
 * {@link #MAX_REDIRECTS} of them, over {@link HttpClients.Kind#LINKS} (never redirected by itself).
 */
public final class CheckedFetch {
    /** Redirects followed at most. */
    public static final int MAX_REDIRECTS = 5;

    private CheckedFetch() {}

    /** The answer, and the address it came from after the redirects. */
    public record Answer(URI uri, HttpResponse<InputStream> response) {}

    /**
     * Asks {@code first} ({@code request} builds each hop's request), following redirects; each hop must be one of
     * {@code schemes} and resolve only to addresses {@code allowed} takes.
     */
    public static Answer open(URI first, Set<String> schemes, Predicate<InetAddress> allowed, Function<URI, HttpRequest> request)
            throws IOException, InterruptedException {
        URI uri = first;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            check(uri, schemes, allowed);
            HttpResponse<InputStream> response = HttpClients.Kind.LINKS.client().send(request.apply(uri), HttpResponse.BodyHandlers.ofInputStream());
            int code = response.statusCode();
            Optional<String> next = response.headers().firstValue("Location");
            if (code < 300 || code >= 400 || next.isEmpty()) return new Answer(uri, response);
            response.body().close();
            uri = uri.resolve(next.orElseThrow());
        }
        throw new IOException(I18n.t("link.tooManyRedirects"));
    }

    private static void check(URI uri, Set<String> schemes, Predicate<InetAddress> allowed) throws IOException {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!schemes.contains(scheme) || uri.getHost() == null || uri.getUserInfo() != null) {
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
}
