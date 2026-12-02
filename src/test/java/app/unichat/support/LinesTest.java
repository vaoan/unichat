package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LinesTest {
    @Test
    void aNameStaysOnOneLineReadingOneWayWithItsEmojiWhole() {
        assertEquals("Ana falsa", Lines.one(" Ana\n falsa\u001b "));
        assertEquals("gpj.exe", Lines.one("\u202egpj.exe"));
        assertEquals("Familia 👨‍👩‍👧", Lines.one("Familia 👨‍👩‍👧"), "joiners stay");
    }

    @Test
    void aCutNeverSplitsACharacter() {
        assertEquals("abc", Lines.cut("abc", 3));
        assertEquals("ab…", Lines.cut("ab😀", 3), "the emoji goes whole");
        assertEquals("…", Lines.cut("😀😀", 1), "none fits: nothing of it");
        String marks = "e" + "\u0301".repeat(10);
        assertEquals("e\u0301\u0301…", Lines.cut(marks, 3), "one character longer than the cut: between code points");
    }
}
