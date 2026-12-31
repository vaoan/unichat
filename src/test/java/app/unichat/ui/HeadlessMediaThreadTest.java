package app.unichat.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The FX thread joins COM only in a headless UI run on Windows, and says so when it can't. */
class HeadlessMediaThreadTest {
    @Test
    void onlyAHeadlessUiRunOnWindowsNeedsIt() {
        assertTrue(HeadlessMediaThread.needed(true, "Headless", "true"));
        assertFalse(HeadlessMediaThread.needed(false, "Headless", "true"), "not on macOS or Linux");
        assertFalse(HeadlessMediaThread.needed(true, null, "true"), "Glass Windows does it itself");
        assertFalse(HeadlessMediaThread.needed(true, "Headless", null), "no UI test, no toolkit started for it");
    }

    @Test
    void aFailedOleInitializeEndsTheRunSayingSo() {
        assertDoesNotThrow(() -> HeadlessMediaThread.check(0));
        assertDoesNotThrow(() -> HeadlessMediaThread.check(1), "already initialized on that thread");
        IllegalStateException e = assertThrows(IllegalStateException.class, () -> HeadlessMediaThread.check(0x80010106));
        assertTrue(String.valueOf(e.getMessage()).contains("80010106"), e.getMessage());
    }
}
