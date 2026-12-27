package app.unichat.ui.timeline;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class RichTextTest {
    @Test
    void aLongAddressIsShortenedOnlyToShow() {
        String url = "https://a.example/" + "x".repeat(100);
        assertEquals(30, RichText.shown(url, 30).length());
        assertEquals("https://a.example/", RichText.shown("https://a.example/", 60));
    }

    @Test
    void anEmojiIsNeverCutInHalf() {
        String cut = RichText.shown("a".repeat(28) + "😀" + "b".repeat(10), 30);
        assertEquals("a".repeat(28) + "…", cut, "the emoji goes whole");
    }
}
