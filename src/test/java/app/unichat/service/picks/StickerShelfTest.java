package app.unichat.service.picks;

import app.unichat.model.StickerPack;
import app.unichat.service.StickerSets;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session's sticker sets: asked again after a minute, asked again when changed while asked, a bounded list. */
final class StickerShelfTest {
    /** Sets answered when the test says; one's own list counted. */
    static final class Sets implements StickerSets {
        final AtomicInteger listed = new AtomicInteger();
        volatile List<StickerPack.Ref> yours = List.of();
        final Map<String, CompletableFuture<StickerPack>> asked = new ConcurrentHashMap<>();
        final List<String> order = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<List<StickerPack.Ref>> stickerPacks() {
            listed.incrementAndGet();
            return CompletableFuture.completedFuture(yours);
        }

        @Override public CompletableFuture<StickerPack> stickerPack(String url) {
            order.add(url);
            CompletableFuture<StickerPack> f = new CompletableFuture<>();
            asked.put(url, f);
            return f;
        }
    }

    private final Sets sets = new Sets();
    private final AtomicLong now = new AtomicLong(1_000_000);
    private final StickerShelf shelf = new StickerShelf(sets, now::get, () -> { });

    /** The ask for {@code url}'s set, which must have been made. */
    private CompletableFuture<StickerPack> asked(String url) {
        return app.unichat.Present.of(sets.asked.get(url));
    }

    private static String link(String name) {
        return "https://t.me/addstickers/" + name;
    }

    private static StickerPack pack(String name) {
        return new StickerPack(name, link(name), List.of());
    }

    @Test
    void anEmptyListOfOnesOwnIsAskedAgainAfterAMinute() {
        shelf.sets();
        shelf.sets();
        assertEquals(1, sets.listed.get(), "asked once: an empty answer stands a minute");
        now.addAndGet(StickerShelf.ASK_AGAIN_MS);
        shelf.sets();
        assertEquals(2, sets.listed.get(), "a minute later, asked again (Telegram may be there now)");
    }

    @Test
    void aSetThatFailedIsTriedAgainAfterAMinute() {
        shelf.open(link("uno"));
        asked(link("uno")).completeExceptionally(new java.io.IOException("not ready"));
        assertTrue(shelf.sets().getFirst().failed());
        shelf.loadAll();
        assertEquals(1, sets.order.size(), "not before a minute");
        now.addAndGet(StickerShelf.ASK_AGAIN_MS);
        shelf.loadAll();
        assertEquals(2, sets.order.size(), "tried again");
    }

    @Test
    void aSetChangedWhileItWasAskedIsAskedAgain() {
        shelf.open(link("uno"));
        CompletableFuture<StickerPack> first = asked(link("uno"));
        shelf.changed(link("uno")); // the core says it changed before the answer came
        first.complete(pack("uno"));
        assertEquals(2, sets.order.size(), "the old answer isn't kept: asked again");
        assertFalse(shelf.sets().getFirst().loaded());
        asked(link("uno")).complete(pack("uno"));
        assertTrue(shelf.sets().getFirst().loaded());
    }

    @Test
    void setsOpenedFromStickersAreBounded() {
        for (int i = 0; i <= StickerShelf.MOST_OPENED; i++) {
            shelf.open(link("s" + i));
            asked(link("s" + i)).complete(pack("s" + i));
        }
        List<app.unichat.api.Picks.StickerSet> listed = shelf.sets();
        assertEquals(StickerShelf.MOST_OPENED, listed.size());
        assertEquals(link("s" + StickerShelf.MOST_OPENED), listed.getFirst().url(), "the newest first");
        assertTrue(listed.stream().noneMatch(s -> s.url().equals(link("s0"))), "the oldest went");
        assertEquals(StickerShelf.MOST_OPENED, shelf.loaded().size(), "and what was brought of it");
        assertEquals(StickerShelf.MOST_OPENED, shelf.held());
    }

    @Test
    void aSetLetGoWhileItWasAskedKeepsNothingOfItsAnswer() {
        for (int i = 0; i <= StickerShelf.MOST_OPENED; i++) shelf.open(link("s" + i)); // none answered yet
        asked(link("s0")).complete(pack("s0"));
        for (int i = 1; i <= StickerShelf.MOST_OPENED; i++) asked(link("s" + i)).completeExceptionally(new java.io.IOException("gone"));
        assertEquals(StickerShelf.MOST_OPENED, shelf.held(), "the first one's answer came after it went: not kept");
        assertTrue(shelf.loaded().isEmpty());
    }
}
