package app.unichat.support;

import org.jspecify.annotations.Nullable;

import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executors;
import java.util.concurrent.Flow;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * A response's body that stops arriving ends in {@link Stalled}: a request's own deadline ({@code HttpRequest.timeout})
 * stops counting once the headers are in, so a server that sent them and then went quiet held its reader (the cloud's
 * round and the vault's lock, the local server's install) for good. No bytes for {@code quiet} and the body is cancelled
 * and fails, whatever reads it ({@code ofString}, {@code ofByteArray}, an {@code ofInputStream} being read). A body nobody
 * reads for that long counts as stalled too: its reader asks for no more.
 */
public final class StalledBody {
    /** No byte for this long and a body gives up. */
    public static final Duration QUIET = Duration.ofSeconds(60);
    /** How a stall's message starts. */
    private static final String SAID = "no byte of the answer for ";

    private static final ScheduledExecutorService GUARD = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "body-stall-guard");
        t.setDaemon(true);
        return t;
    });

    private StalledBody() {}

    /** {@code handler}'s bodies, each failing with {@link Stalled} when no byte comes for {@code quiet}. */
    public static <T> HttpResponse.BodyHandler<T> of(HttpResponse.BodyHandler<T> handler, Duration quiet) {
        return info -> new Guarded<>(handler.apply(info), quiet);
    }

    /**
     * Whether {@code e}, or what caused it, is a body that stopped arriving. {@code HttpClient.send} throws a new
     * {@link HttpTimeoutException} with the stall's message, not the stall itself: that message says it too.
     */
    public static boolean stalled(@Nullable Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof Stalled || (t instanceof HttpTimeoutException && String.valueOf(t.getMessage()).startsWith(SAID))) return true;
        }
        return false;
    }

    /** A body that stopped arriving. */
    public static final class Stalled extends HttpTimeoutException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        Stalled(Duration quiet) {
            super(SAID + quiet);
        }
    }

    /** The body as {@code inner} reads it, told it failed when it stops: every call to it under one lock, never two at once. */
    private static final class Guarded<T> implements HttpResponse.BodySubscriber<T> {
        private final HttpResponse.BodySubscriber<T> inner;
        private final Duration quiet;
        private final Object lock = new Object();
        private long last = System.nanoTime();
        private boolean over;
        private Flow.@Nullable Subscription subscription;
        private @Nullable ScheduledFuture<?> guard;

        Guarded(HttpResponse.BodySubscriber<T> inner, Duration quiet) {
            this.inner = inner;
            this.quiet = quiet;
        }

        @Override
        public CompletionStage<T> getBody() {
            return inner.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription s) {
            long every = Math.clamp(quiet.toMillis() / 4, 1, 1000);
            synchronized (lock) {
                subscription = s;
                last = System.nanoTime();
                guard = GUARD.scheduleWithFixedDelay(this::check, every, every, TimeUnit.MILLISECONDS);
                inner.onSubscribe(s);
            }
        }

        @Override
        public void onNext(List<ByteBuffer> item) {
            synchronized (lock) {
                if (over) return;
                last = System.nanoTime();
                inner.onNext(item);
            }
        }

        @Override
        public void onError(Throwable e) {
            synchronized (lock) {
                if (end()) inner.onError(e);
            }
        }

        @Override
        public void onComplete() {
            synchronized (lock) {
                if (end()) inner.onComplete();
            }
        }

        private void check() {
            synchronized (lock) {
                if (over || System.nanoTime() - last < quiet.toNanos()) return;
                end();
                inner.onError(new Stalled(quiet)); // first: what the connection says once cancelled comes to an ended body
                if (subscription != null) subscription.cancel();
            }
        }

        /** Over from now on (the guard stopped); whether it was still going. Under the lock. */
        private boolean end() {
            if (over) return false;
            over = true;
            if (guard != null) guard.cancel(false);
            return true;
        }
    }
}
