package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The one accent and case folding of the core: chat search, emoji search and how alike a draft and its sent text are. */
class FoldingTest {
    @Test
    void foldsAccentsAndCaseAway() {
        assertEquals("mama jose pena", Folding.fold("MAMÁ José Peña"));
        assertEquals("ca", Folding.fold("C\u0327a\u0301"), "a combining mark written apart goes too");
        assertEquals("", Folding.fold(null), "nothing is nothing");
    }
}
