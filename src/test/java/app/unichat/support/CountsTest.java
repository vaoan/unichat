package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CountsTest {
    @Test
    void aBadgeShowsTheCountUpTo99() {
        assertEquals("0", Counts.badge(0));
        assertEquals("99", Counts.badge(99));
        assertEquals("99+", Counts.badge(100));
    }
}
