package app.unichat.matrix;

import app.unichat.model.StickerPack;
import app.unichat.service.ManualWork;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A set kept is answered at once and checked with the bridge behind, at most once per {@link StickerPackKeeper#RECHECK}
 * and one ask at a time; what changed replaces the copy and is told, a bridge that fails leaves the copy.
 */
class StickerPackKeeperTest {
    private static final String URL = "https://t.me/addstickers/Vaoan";
    private static final ObjectMapper JSON = new ObjectMapper();

    @TempDir Path dir;
    private final ManualWork asks = new ManualWork();
    private final ManualWork checks = new ManualWork();
    private final AtomicLong now = new AtomicLong(1_000_000);
    private final AtomicInteger asked = new AtomicInteger();
    private final AtomicReference<JsonNode> onTheBridge = new AtomicReference<>(set("a", "b"));
    private final AtomicReference<java.io.IOException> bridgeFails = new AtomicReference<>();
    private final List<String> told = new CopyOnWriteArrayList<>();

    /** A set's content as the bridge gives it, one sticker per name. */
    private static JsonNode set(String... stickers) {
        StringBuilder images = new StringBuilder();
        for (String s : stickers) {
            if (!images.isEmpty()) images.append(',');
            images.append('"').append(s).append("\":{\"url\":\"mxc://server/").append(s)
                    .append("\",\"info\":{\"mimetype\":\"image/png\",\"w\":8,\"h\":8}}");
        }
        try {
            return JSON.readTree("{\"pack\":{\"display_name\":\"Vaoan\"},\"images\":{" + images + "}}");
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private StickerPackCache disk() {
        return new StickerPackCache(dir);
    }

    private StickerPackKeeper keeper() {
        StickerPackKeeper k = new StickerPackKeeper(disk(), url -> {
            asked.incrementAndGet();
            java.io.IOException e = bridgeFails.get();
            if (e != null) throw e;
            return onTheBridge.get();
        }, asks, checks, now::get);
        k.addListener(told::add);
        return k;
    }

    private static List<String> stickers(CompletableFuture<StickerPack> f) throws ExecutionException, InterruptedException {
        assertTrue(f.isDone(), "answered without waiting");
        return f.get().stickers().stream().map(i -> i.url().substring(i.url().lastIndexOf('/') + 1)).toList();
    }

    @Test
    void aSetKeptFromBeforeIsAnsweredAtOnceAndItsNewStickersReplaceItBehind() throws Exception {
        disk().put(URL, set("a"));
        StickerPackKeeper k = keeper();
        CompletableFuture<StickerPack> first = k.pack(URL);
        asks.runAll(); // reading the disk
        assertEquals(List.of("a"), stickers(first), "the copy kept, the bridge not waited on");
        assertEquals(0, asked.get());
        assertEquals(1, checks.pending(), "the bridge is asked behind");
        checks.runAll();
        assertEquals(1, asked.get());
        assertEquals(List.of(URL), told, "the set changed: windows are told");
        assertEquals(List.of("a", "b"), stickers(k.pack(URL)), "the new stickers, at once from memory");
        assertEquals(set("a", "b"), disk().any(URL), "and on disk");
        assertEquals(0, asks.pending());
    }

    @Test
    void aSecondOpenWithinTenMinutesDoesntAskAgain() throws Exception {
        disk().put(URL, set("a"));
        StickerPackKeeper k = keeper();
        var _ = k.pack(URL);
        asks.runAll();
        checks.runAll();
        now.addAndGet(StickerPackKeeper.RECHECK.toMillis() - 1);
        assertEquals(List.of("a", "b"), stickers(k.pack(URL)));
        assertEquals(0, checks.pending(), "checked a moment ago");
        now.addAndGet(1);
        var _ = k.pack(URL);
        assertEquals(1, checks.pending(), "ten minutes on, it's checked again");
        checks.runAll();
        assertEquals(2, asked.get());
        assertEquals(List.of(URL), told, "the same answer tells nothing");
    }

    @Test
    void aFailingBridgeKeepsTheCopy() throws Exception {
        disk().put(URL, set("a"));
        bridgeFails.set(new java.io.IOException("bridge down"));
        StickerPackKeeper k = keeper();
        var _ = k.pack(URL);
        asks.runAll();
        checks.runAll();
        assertEquals(1, asked.get());
        assertEquals(List.of("a"), stickers(k.pack(URL)), "the copy stays");
        assertEquals(1, checks.pending(), "a failure isn't a check: the next open asks again");
        checks.runAll();
        assertEquals(set("a"), disk().any(URL));
        assertEquals(List.of(), told);
        CompletableFuture<StickerPack> fresh = k.fresh(URL);
        asks.runAll();
        assertEquals(List.of("a"), stickers(fresh), "asked afresh, the copy will do");
    }

    @Test
    void twoOpensAtOnceMeanOneAsk() throws Exception {
        StickerPackKeeper k = keeper();
        CompletableFuture<StickerPack> one = k.pack(URL);
        CompletableFuture<StickerPack> two = k.pack(URL);
        asks.runAll();
        assertEquals(1, asked.get(), "never brought: asked once for both");
        assertEquals(stickers(one), stickers(two));
        assertEquals(List.of(), told, "nothing was shown before: nothing changed");
        now.addAndGet(StickerPackKeeper.RECHECK.toMillis());
        var _ = k.pack(URL);
        var _ = k.pack(URL);
        assertEquals(1, checks.pending(), "a check going is the only one");
        CompletableFuture<StickerPack> fresh = k.fresh(URL);
        assertEquals(0, asks.pending(), "asked afresh meanwhile, it waits on the check going");
        checks.runAll();
        assertEquals(2, asked.get());
        assertEquals(List.of("a", "b"), stickers(fresh));
    }

    @Test
    void aSetNeverBroughtFailsWhenTheBridgeCant() {
        bridgeFails.set(new java.io.IOException("no connected Telegram account"));
        CompletableFuture<StickerPack> f = keeper().pack(URL);
        asks.runAll();
        assertTrue(f.isDone());
        assertThrows(ExecutionException.class, f::get);
    }
}
