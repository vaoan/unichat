package app.unichat.ui.media;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** Decoded pictures kept by how much memory they take, the least recently used going first. */
class PixelLruTest {
    private static PixelLru<String> lru(long budget) {
        return new PixelLru<>(budget, s -> s.length());
    }

    @Test
    void whatsKeptNeverTakesMoreThanItsBudget() {
        PixelLru<String> kept = lru(10);
        kept.put("a", "aaaa");
        kept.put("b", "bbbb");
        kept.put("c", "cccc");
        assertEquals(8, kept.bytes());
        assertNull(kept.get("a"), "the oldest went to make room");
        assertNotNull(kept.get("b"));
        assertNotNull(kept.get("c"));
    }

    @Test
    void theOneLookedAtLastStaysWhenRoomIsMade() {
        PixelLru<String> kept = lru(10);
        kept.put("a", "aaaa");
        kept.put("b", "bbbb");
        assertNotNull(kept.get("a")); // looked at again: "b" is now the least recently used
        kept.put("c", "cccc");
        assertNotNull(kept.get("a"));
        assertNull(kept.get("b"));
    }

    @Test
    void oneBiggerThanTheBudgetIsKeptAloneUntilTheNext() {
        PixelLru<String> kept = lru(4);
        kept.put("a", "aa");
        kept.put("big", "bigbigbig");
        assertNotNull(kept.get("big"), "what was just decoded is shown, whatever its size");
        assertNull(kept.get("a"));
        assertEquals(9, kept.bytes());
        kept.put("b", "bb");
        assertNull(kept.get("big"));
        assertEquals(2, kept.bytes());
    }

    @Test
    void puttingTheSameKeyAgainCountsItOnce() {
        PixelLru<String> kept = lru(100);
        kept.put("a", "aaaa");
        kept.put("a", "aa");
        assertEquals(2, kept.bytes());
        assertEquals(1, kept.size());
    }

    @Test
    void clearedItHoldsNothing() {
        PixelLru<String> kept = lru(100);
        kept.put("a", "aaaa");
        kept.clear();
        assertEquals(0, kept.bytes());
        assertNull(kept.get("a"));
    }
}
