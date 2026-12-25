package app.unichat.matrix;

import app.unichat.login.BridgeStickerPacks;
import app.unichat.model.StickerPack;
import com.fasterxml.jackson.databind.JsonNode;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Sticker sets as last brought, answered at once and checked behind: a copy (in memory, else on disk, however old)
 * not checked with the bridge in the last {@link #RECHECK} is asked again in the background. One ask per set at a
 * time; its answer replaces the copy, on disk too, and a set that changed is told to every listener, so a window
 * showing it draws it again. With no copy the set is asked for and waited on.
 */
final class StickerPackKeeper {
    /** How long a set checked with the bridge is taken as it is: the person may add stickers to their own set any time. */
    static final Duration RECHECK = Duration.ofMinutes(10);

    /** Asks the bridge for a set's content; throws when none can bring it. */
    @FunctionalInterface
    interface Bridge {
        JsonNode raw(String url) throws IOException, InterruptedException;
    }

    private final StickerPackCache disk;
    private final Bridge bridge;
    /** Where an ask someone waits on runs (a set never brought, or asked afresh). */
    private final Executor asks;
    /** Where the checks behind run: one after another, since each set is asked of Telegram sticker by sticker. */
    private final Executor checks;
    private final LongSupplier clock;
    private final Map<String, StickerPack> kept = new ConcurrentHashMap<>();
    private final Map<String, Long> checkedAt = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<StickerPack>> asking = new ConcurrentHashMap<>();
    private final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    StickerPackKeeper(StickerPackCache disk, Bridge bridge, Executor asks, Executor checks, LongSupplier clock) {
        this.disk = disk;
        this.bridge = bridge;
        this.asks = asks;
        this.checks = checks;
        this.clock = clock;
    }

    /** {@code url}'s set: the copy kept, at once (checked behind when due), else brought from the bridge. */
    CompletableFuture<StickerPack> pack(String url) {
        StickerPack known = kept.get(url);
        if (known != null) return answered(url, known);
        return CompletableFuture.supplyAsync(() -> keptOnDisk(url), asks)
                .thenCompose(p -> p == null ? ask(url, asks) : answered(url, p));
    }

    /** {@code url}'s set from the bridge, waited on (it changes what the stickers are); the copy kept if it can't. */
    CompletableFuture<StickerPack> fresh(String url) {
        return ask(url, asks);
    }

    /** Told, on any thread, the link of each set whose stickers changed. */
    void addListener(Consumer<String> l) { listeners.add(l); }

    private CompletableFuture<StickerPack> answered(String url, StickerPack p) {
        Long at = checkedAt.get(url);
        if (at == null || clock.getAsLong() - at >= RECHECK.toMillis()) {
            var _ = ask(url, checks);
        }
        return CompletableFuture.completedFuture(p);
    }

    private @Nullable StickerPack keptOnDisk(String url) {
        JsonNode content = disk.any(url);
        if (content == null) return null;
        StickerPack p = BridgeStickerPacks.pack(content, url);
        StickerPack before = kept.putIfAbsent(url, p);
        return before == null ? p : before;
    }

    /** The ask going for {@code url}, or a new one on {@code on}: never two for one set at once. */
    private CompletableFuture<StickerPack> ask(String url, Executor on) {
        CompletableFuture<StickerPack> mine = new CompletableFuture<>();
        CompletableFuture<StickerPack> going = asking.putIfAbsent(url, mine);
        if (going != null) return going;
        try {
            on.execute(() -> bring(url, mine));
        } catch (RejectedExecutionException e) {
            asking.remove(url, mine);
            mine.completeExceptionally(e);
        }
        return mine;
    }

    private void bring(String url, CompletableFuture<StickerPack> mine) {
        StickerPack before = kept.get(url);
        StickerPack now;
        try {
            JsonNode content = bridge.raw(url);
            now = BridgeStickerPacks.pack(content, url);
            disk.put(url, content);
            kept.put(url, now);
            checkedAt.put(url, clock.getAsLong());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            keepCopy(url, before, mine, e);
            return;
        } catch (IOException | RuntimeException e) {
            keepCopy(url, before, mine, e);
            return;
        }
        asking.remove(url, mine);
        mine.complete(now);
        if (before != null && !before.equals(now)) for (Consumer<String> l : listeners) l.accept(url);
    }

    /** The bridge couldn't answer: the copy kept will do; with none, the ask fails. */
    private void keepCopy(String url, @Nullable StickerPack before, CompletableFuture<StickerPack> mine, Exception why) {
        asking.remove(url, mine);
        StickerPack copy = before != null ? before : keptOnDisk(url);
        if (copy == null) {
            mine.completeExceptionally(why);
            return;
        }
        System.err.println("Sticker set not checked with the bridge, the copy kept stays: " + why);
        mine.complete(copy);
    }
}
