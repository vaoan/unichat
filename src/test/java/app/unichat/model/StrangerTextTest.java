package app.unichat.model;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a stranger writes can't break how it's drawn: line ends, invisible controls, text turned around, stacked marks. */
class StrangerTextTest {
    /** Written by code point: the compiler refuses direction marks in the source, escaped or not. */
    private static String ch(int... cps) {
        StringBuilder b = new StringBuilder();
        for (int cp : cps) b.appendCodePoint(cp);
        return b.toString();
    }

    @Test
    void everyKindOfLineEndBecomesOne() {
        assertEquals("a\nb\n\nc\nd\ne\nf", StrangerText.clean("a\r\nb\r\n\r\nc\rd" + ch(0x2028) + "e" + ch(0x2029) + "f"));
        assertEquals("a\nb", StrangerText.clean("a" + ch(0x85) + "b"));
    }

    @Test
    void invisibleControlsGoButTabsAndLineEndsStay() {
        assertEquals("a\tb\nc", StrangerText.clean("a\tb\nc"));
        assertEquals("abcd", StrangerText.clean("a" + ch(0) + "b" + ch(7) + "c" + ch(0x1B) + "d"));
        assertEquals("ab", StrangerText.clean("a" + ch(0x9B) + "b"));
    }

    @Test
    void textCantBeTurnedAround() {
        assertEquals("facturafdp.exe", StrangerText.clean("factura" + ch(0x202E) + "fdp.exe"));
        assertEquals("ab", StrangerText.clean("a" + ch(0x202A, 0x202B, 0x202C, 0x202D, 0x2066, 0x2067, 0x2068, 0x2069) + "b"));
    }

    @Test
    void marksStackedPastFourGo() {
        String acute = ch(0x301);
        assertEquals("e" + acute.repeat(4) + "x", StrangerText.clean("e" + acute.repeat(40) + "x"));
    }

    @Test
    void realWritingIsLeftAsItIs() {
        String[] texts = {
            "Hola, " + ch(0xA1) + "qu" + ch(0xE9) + " tal? " + ch(0xD1),
            "Vi" + ch(0x1EC7) + "t: e" + ch(0x302, 0x323) + " o" + ch(0x31B, 0x303),
            ch(0x939, 0x93F, 0x928, 0x94D, 0x926, 0x940),
            ch(0x645, 0x631, 0x62D, 0x628, 0x627),
            ch(0x5E9, 0x5B8, 0x5C1, 0x5DC, 0x5D5, 0x5B9, 0x5DD),
            ch(0x1F468, 0x200D, 0x1F469, 0x200D, 0x1F467) + " " + ch(0x1F44D, 0x1F3FD) + " " + ch(0x31, 0xFE0F, 0x20E3)
                    + " " + ch(0x1F3F4, 0xE0067, 0xE0062, 0xE0065, 0xE006E, 0xE0067, 0xE007F),
            "a" + ch(0x200E) + "b" + ch(0x200F) + "c",
            "line\nnext\twith a tab",
        };
        for (String s : texts) assertEquals(s, StrangerText.clean(s), s);
    }

    @Test
    void textWithNothingToCleanIsGivenBackAsItIs() {
        String s = "plain text";
        assertEquals(s, StrangerText.clean(s));
    }
}
