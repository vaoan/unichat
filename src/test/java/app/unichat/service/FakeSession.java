package app.unichat.service;

import app.unichat.api.CloudSync;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/** A session with no cloud (or the test's) that counts its sign-outs. */
public final class FakeSession implements Session {
    private final AtomicInteger logouts = new AtomicInteger();
    private final @Nullable CloudSync cloud;

    public FakeSession() { this(null); }

    public FakeSession(@Nullable CloudSync cloud) { this.cloud = cloud; }

    /** How many times it signed out. */
    public int logouts() { return logouts.get(); }

    @Override public @Nullable CloudSync cloud() { return cloud; }

    @Override public void onShown(@Nullable Shown shown) { /* tells nothing */ }

    @Override public CompletableFuture<Void> logout() {
        logouts.incrementAndGet();
        return CompletableFuture.completedFuture(null);
    }

    @Override public void stop() { /* nothing runs */ }
}
