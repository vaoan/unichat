package app.unichat.support;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;

/**
 * The HTTP clients Unichat shares, one per kind of use. Each {@link HttpClient} keeps a selector thread, a pool of
 * workers, buffers and its connections for as long as it lives: the core had ten, most for the same settings. A kind
 * exists only for settings that truly differ (where redirects go, which connections a pool may hold); a request's own
 * timeout stays on the request. Each is built the first time it's asked for, and again only if it ended (a selector
 * that died fails every request from then on).
 */
public final class HttpClients {
    /** The kinds, each with why it's apart. */
    public enum Kind {
        /**
         * The servers on this computer Unichat starts and talks to (tuwunel's probes and registration, the bridges'
         * provisioning, Chrome's DevTools, a window's core): never redirected, HTTP/1.1 (no "Upgrade: h2c", see
         * {@link Requests}). No connect timeout: a port here answers or refuses at once, and every request has its own.
         */
        LOCAL(b -> b.version(HttpClient.Version.HTTP_1_1)),
        /**
         * The Matrix homeserver: media may be redirected to where it is. No connect timeout: the JDK's pooled connection
         * keeps its connect timer, and the timer the exchange that opened it, with its whole response (the first full
         * /sync's 78 MB, for as long as the connection lived); each request has its own, which covers connecting.
         */
        MATRIX(b -> b.followRedirects(HttpClient.Redirect.NORMAL)),
        /** The internet, nothing signed in carried: GIF search and files, downloads, the cloud's WebDAV and pCloud. */
        WEB(b -> b.followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20))),
        /**
         * The internet with a token or cookies (Dropbox, Meta's sessions): never redirected, so what a request carries
         * never follows a redirect somewhere else, and Meta's cookies aren't erased by one (server/MetaSessions).
         */
        SIGNED(b -> b.connectTimeout(Duration.ofSeconds(20))),
        /**
         * The links in messages ({@code links/LinkInspector}), never redirected (it checks each hop itself). Its own
         * pool: every connection in it was opened to an address the inspector checked, never one another part opened.
         */
        LINKS(b -> b.connectTimeout(Duration.ofSeconds(10)));

        private final UnaryOperator<HttpClient.Builder> settings;

        Kind(UnaryOperator<HttpClient.Builder> settings) {
            this.settings = settings;
        }

        /** This kind's shared client. */
        public HttpClient client() {
            return of(this);
        }

        /** A client of its own with this kind's settings, for whoever closes it when done (a test). */
        public HttpClient fresh() {
            BUILT.incrementAndGet();
            return settings.apply(HttpClient.newBuilder()).build();
        }
    }

    private static final Map<Kind, HttpClient> CLIENTS = new EnumMap<>(Kind.class);
    private static final AtomicInteger BUILT = new AtomicInteger();

    private HttpClients() {}

    /** The shared client of {@code kind}: built when first asked, and again once one ended. */
    public static synchronized HttpClient of(Kind kind) {
        HttpClient c = CLIENTS.get(kind);
        if (c == null || c.isTerminated()) {
            c = kind.fresh();
            CLIENTS.put(kind, c);
        }
        return c;
    }

    /** How many clients were built in this program so far: what a test counts. */
    public static int built() {
        return BUILT.get();
    }
}
