package app.unichat.cloud;

import app.unichat.support.I18n;
import app.unichat.support.SameOriginRedirects;
import app.unichat.support.StalledBody;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.time.Duration;

/** Sending a request to a storage service, its failures said the same way whichever service it is. */
final class Http {
    /** The slowest a connection that still works sends a file at: what an upload's answer may wait for, per byte. */
    static final long SLOWEST_BYTES_PER_SECOND = 16 * 1024;
    /** A body of unknown size: as long as a big file at the slowest may take, still never forever. */
    static final Duration UNKNOWN_SIZE = Duration.ofHours(6);

    private Http() {}

    /**
     * {@code r} with a deadline for its answer: its own (a question's), else {@link WebDav#ANSWER} and the time its body
     * takes going up at {@link #SLOWEST_BYTES_PER_SECOND}. A file going up or down had none, and a server (or a loopback)
     * that stopped answering held a round, and the vault's lock with it, for good.
     */
    static HttpRequest bounded(HttpRequest r) {
        if (r.timeout().isPresent()) return r;
        long bytes = r.bodyPublisher().map(HttpRequest.BodyPublisher::contentLength).orElse(0L);
        Duration going = bytes < 0 ? UNKNOWN_SIZE : Duration.ofSeconds(bytes / SLOWEST_BYTES_PER_SECOND);
        return HttpRequest.newBuilder(r, (name, value) -> true).timeout(WebDav.ANSWER.plus(going)).build(); // lesson-ok: plain-http-request a copy keeps its version
    }

    /**
     * {@code client.send}, its redirects followed only within the account's origin when signed or carrying a body
     * ({@link SameOriginRedirects}), where a server that never answered in time, or whose answer stopped arriving
     * ({@link StalledBody}), is {@code cloud.error.noAnswer} and an interrupted wait an {@link IOException} that keeps the
     * thread's interrupt.
     */
    static <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler) throws IOException {
        return send(client, request, handler, StalledBody.QUIET);
    }

    /** {@link #send(HttpClient, HttpRequest, HttpResponse.BodyHandler)}, a body giving up after {@code quiet} without a byte. */
    static <T> HttpResponse<T> send(HttpClient client, HttpRequest request, HttpResponse.BodyHandler<T> handler, Duration quiet)
            throws IOException {
        StalledBody.Watch watch = StalledBody.watch(quiet);
        try {
            return SameOriginRedirects.send(client, bounded(request), watch.of(handler));
        } catch (HttpTimeoutException e) {
            throw noAnswer(e);
        } catch (IOException e) {
            if (watch.stalled()) throw noAnswer(e); // the answer stopped before it was handed back
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }

    /** What a server that stopped answering is said as, whatever was waiting for it (the headers, or a body being read). */
    static IOException noAnswer(Throwable e) {
        return new IOException(I18n.t("cloud.error.noAnswer"), e);
    }
}
