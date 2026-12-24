package app.unichat.cloud;

import app.unichat.support.I18n;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;

/**
 * What signing in through the browser needs on this computer, for any service: a server on 127.0.0.1 only, at the
 * fixed port the services have registered ({@link #PORT}), a random {@code state} that ties the answer to the request,
 * and reading and answering the browser.
 */
final class Loopback {
    /** Fixed: a service only sends the browser back to the address registered with its app. */
    static final int PORT = 43117;
    /** One for every state: a SecureRandom is safe to share between threads, and its strength doesn't come from a new one. */
    private static final SecureRandom RANDOM = new SecureRandom();
    /** How long a sign-in waits for the browser: one left there gives the port back by itself. */
    static final Duration DEADLINE = Duration.ofMinutes(10);

    private Loopback() {}

    /**
     * The server, its answers worked out off its dispatcher: stopping it (a sign-in cancelled, a session ending) joins
     * the dispatcher, which would otherwise wait for a token exchange still going (30 s at most, with every lock its
     * caller holds).
     */
    static HttpServer server(int port) throws IOException {
        HttpServer s = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 0);
        s.setExecutor(java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor());
        return s;
    }

    /** The browser left past the deadline: nothing went wrong, the person didn't finish. */
    static final class Expired extends IOException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Expired(String message) {
            super(message);
        }
    }

    /**
     * Listens until {@code result} ends (answered, declined, cancelled), or until {@code deadline} if the person leaves the
     * browser: then it fails, and the port is free again before anyone hears it (the next "Connect" found it busy until
     * a restart).
     */
    static void until(HttpServer server, CompletableFuture<?> result, Duration deadline) {
        until(server, result, deadline, "cloud.signIn.expired");
    }

    /** As above, the deadline told with {@code expiredKey}'s words. */
    static void until(HttpServer server, CompletableFuture<?> result, Duration deadline, String expiredKey) {
        // allOf: the same ending, as a typed future (a lambda on a CompletableFuture<?> is misread by CodeQL's unused-parameter)
        var _ = CompletableFuture.allOf(result).whenComplete((_, _) -> server.stop(0));
        CompletableFuture.delayedExecutor(deadline.toNanos(), TimeUnit.NANOSECONDS).execute(() -> {
            if (result.isDone()) return;
            server.stop(0);
            result.completeExceptionally(new Expired(I18n.t(expiredKey)));
        });
    }

    /** Whether the {@code state} that came back is ours, in constant time: how long it takes says nothing of ours. */
    static boolean ours(String state, @Nullable String back) {
        return back != null && MessageDigest.isEqual(state.getBytes(StandardCharsets.UTF_8), back.getBytes(StandardCharsets.UTF_8));
    }

    static String random(int bytes) {
        byte[] b = new byte[bytes];
        RANDOM.nextBytes(b);
        return HexFormat.of().formatHex(b);
    }

    static Map<String, String> query(@Nullable String raw) {
        Map<String, String> q = new HashMap<>();
        if (raw == null) return q;
        for (String pair : raw.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) q.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                    URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
        }
        return q;
    }

    static void reply(HttpExchange x, int code, String type, String body) throws IOException {
        byte[] b = body.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(code, b.length);
        try (var out = x.getResponseBody()) { // a page of a few KB: lesson-ok: http-answer-whole
            out.write(b);
        }
    }

    /** A page the browser shows when it's over: plain words, nothing else. */
    static String page(String text) {
        return "<!doctype html><meta charset=\"utf-8\"><title>Unichat</title>"
                + "<body style=\"font-family: system-ui, sans-serif; padding: 3em; text-align: center\"><p>"
                + text.replace("&", "&amp;").replace("<", "&lt;") + "</p>";
    }
}
