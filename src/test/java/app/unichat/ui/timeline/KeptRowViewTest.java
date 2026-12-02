package app.unichat.ui.timeline;

import app.unichat.autosave.SavedText;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a kept row says: a stranger's text and name, cut to a size, never through the middle of a character. */
class KeptRowViewTest {
    private static SavedText said(String from, String text) {
        Instant at = Instant.parse("2026-11-01T10:00:00Z");
        return new SavedText("$k", "!c:servidor", at, at, from, "@a:servidor", false, text, false);
    }

    private static boolean wholeCharacters(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c) && (i + 1 == s.length() || !Character.isLowSurrogate(s.charAt(i + 1)))) return false;
            if (Character.isLowSurrogate(c) && (i == 0 || !Character.isHighSurrogate(s.charAt(i - 1)))) return false;
        }
        return true;
    }

    @Test
    void aLongTextIsCutBetweenWholeCharacters() {
        String text = "a".repeat(KeptRowView.MAX_TEXT - 1) + "😀" + "b";
        String drawn = KeptRowView.text(said("Andrés", text));
        assertTrue(wholeCharacters(drawn), "no half of the emoji left");
        assertEquals("a".repeat(KeptRowView.MAX_TEXT - 1) + "…", drawn, "the emoji that didn't fit goes whole");
        String flag = "a".repeat(KeptRowView.MAX_TEXT - 3) + "🇨🇴" + "b";
        assertEquals("a".repeat(KeptRowView.MAX_TEXT - 3) + "…", KeptRowView.text(said("Andrés", flag)), "nor half a flag");
    }

    @Test
    void aLongSenderNameIsCapped() {
        String name = KeptRowView.sender(said("Andrés".repeat(1_000), "hola"));
        assertTrue(name.length() <= KeptRowView.MAX_NAME + 1, name.length() + " characters");
        assertTrue(name.endsWith("…"));
        assertFalse(KeptRowView.sender(said("Ana\nFalsa", "hola")).contains("\n"), "and on one line");
    }
}
