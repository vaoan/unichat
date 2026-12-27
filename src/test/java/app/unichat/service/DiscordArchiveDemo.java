package app.unichat.service;

import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The demo with a Discord bridge whose archived servers' rooms can go ({@link DiscordArchive}): it holds {@link #held}
 * archived servers and rooms, counts each {@link DiscordArchive#freeNow} in {@link #runs}, and a run ends when the test completes
 * {@link #run}; while {@link #connected} is false a run fails at once with {@link DiscordArchive.NotConnected}.
 */
public class DiscordArchiveDemo extends BridgeDemo {
    public volatile DiscordArchive.Archived held = new DiscordArchive.Archived(0, 0);
    public volatile boolean connected = true;
    /** Unichat caught up: false, a run fails at once with {@link DiscordArchive.NotReady}. */
    public volatile boolean ready = true;
    /** The chats that are whole Discord servers. */
    public final java.util.Set<String> servers = java.util.concurrent.ConcurrentHashMap.newKeySet();
    public final AtomicInteger runs = new AtomicInteger();
    /** The run going, if any: the test completes it. */
    public volatile @Nullable CompletableFuture<DiscordArchive.Freed> run;

    private final DiscordArchive archive = new DiscordArchive() {
        @Override public Archived archived() { return held; }

        @Override public boolean isServer(String chatId) { return servers.contains(chatId); }

        @Override public boolean freeing() {
            CompletableFuture<Freed> r = run;
            return r != null && !r.isDone();
        }

        @Override public synchronized CompletableFuture<Freed> freeNow() {
            CompletableFuture<Freed> r = run;
            if (r != null && !r.isDone()) return r;
            if (!connected) return CompletableFuture.failedFuture(new NotConnected());
            if (!ready) return CompletableFuture.failedFuture(new NotReady());
            runs.incrementAndGet();
            CompletableFuture<Freed> fresh = new CompletableFuture<>();
            run = fresh;
            return fresh;
        }
    };

    @Override public DiscordArchive discordArchive() { return archive; }
}
