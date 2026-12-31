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

    private static final ScheduledExecutorService GUARD = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "body-stall-guard");
        t.setDaemon(true);
        return t;
    });

    private StalledBody() {}

    /** A watch over one request's bodies: each fails with {@link Stalled} when no byte comes for {@code quiet}. */
    public static Watch watch(Duration quiet) {
        return new Watch(quiet);
    }

    /**
     * Whether {@code e}, or what caused it, is a body that stopped arriving, as a stream being read says it. What
     * {@code HttpClient.send} throws is its own (the stall may come before it hands the answer back, the connection's
     * end first): ask the request's {@link Watch#stalled()}.
     */
    public static boolean stalled(@Nullable Throwable e) {
        for (Throwable t = e; t != null; t = t.getCause()) {
            if (t instanceof Stalled) return true;
        }
        return false;
    }

    /** One request's bodies under the guard, and whether one of them stalled. */
    public static final class Watch {
        private final Duration quiet;
        private volatile boolean stalled;

        private Watch(Duration quiet) {
            this.quiet = quiet;
        }

        /** {@code handler}'s bodies, each failing with {@link Stalled} when no byte comes for this watch's time. */
        public <T> HttpResponse.BodyHandler<T> of(HttpResponse.BodyHandler<T> handler) {
            return info -> new Guarded<>(handler.apply(info), this);
        }

        /** Whether a body stopped arriving: what failed the request, whatever its exception says. */
        public boolean stalled() {
            return stalled;
        }
    }

    /** A body that stopped arriving. */
    public static final class Stalled extends HttpTimeoutException {
        @java.io.Serial
        private static final long serialVersionUID = 1L;

        public Stalled(Duration quiet) {
            super("no byte of the answer for " + quiet);
        }
    }

    /** The body as {@code inner} reads it, told it failed when it stops: every call to it under one lock, never two at once. */
    private static final class Guarded<T> implements HttpResponse.BodySubscriber<T> {
        private final HttpResponse.BodySubscriber<T> inner;
        private final Watch watch;
        private final Duration quiet;
        private final Object lock = new Object();
        private long last = System.nanoTime();
        private boolean over;
        private Flow.@Nullable Subscription subscription;
        private @Nullable ScheduledFuture<?> guard;

        Guarded(HttpResponse.BodySubscriber<T> inner, Watch watch) {
            this.inner = inner;
            this.watch = watch;
            this.quiet = watch.quiet;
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
                watch.stalled = true;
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
