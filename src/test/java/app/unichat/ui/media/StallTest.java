package app.unichat.ui.media;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

class StallTest {
    @Test
    void aTimeThatMovesIsNoStall() {
        Stall s = new Stall();
        for (int i = 0; i < 20; i++) assertFalse(s.stillAt(i * 100.0));
    }

    @Test
    void theSameTimeAtThreeChecksInARowIsAStallSaidOnce() {
        Stall s = new Stall();
        List<Boolean> said = new ArrayList<>();
        for (int i = 0; i <= Stall.CHECKS + 2; i++) said.add(s.stillAt(500));
        assertEquals(List.of(false, false, false, true, false, false), said, "the first heard, then three still: once");
    }

    @Test
    void aTimeThatMovesOrPlaysAgainStartsTheCountOver() {
        Stall s = new Stall();
        s.stillAt(500);
        s.stillAt(500);
        s.stillAt(500);
        assertFalse(s.stillAt(600), "it moved");
        s.stillAt(600);
        s.stillAt(600);
        s.reset();
        assertFalse(s.stillAt(600), "paused and playing again: nothing heard yet");
        assertFalse(s.stillAt(600));
    }
}
