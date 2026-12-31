package app.unichat.support;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Every test runs under {@link PlainLook} (META-INF/services): asked how to look, the computer running it isn't. */
class PlainLookTest {
    @Test
    void theComputerRunningATestIsNeverAskedHowToLook() {
        SystemLook.askAgain();
        assertFalse(SystemLook.reducedMotion());
        assertFalse(SystemLook.dark());
        assertFalse(SystemLook.highContrast());
        assertEquals(3, PlainLook.ASKED.size(), "asked PlainLook, not the computer: " + PlainLook.ASKED);
    }
}
