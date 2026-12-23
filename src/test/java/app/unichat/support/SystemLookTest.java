package app.unichat.support;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the computer says about how apps should look, asked once, and no when it can't be asked. */
class SystemLookTest {
    @AfterEach
    void real() { SystemLook.probe(cmd -> Processes.capture(cmd, 3).out()); }

    @Test
    void aProbeThatFailsSaysOff() {
        SystemLook.probe(cmd -> { throw new IOException("no such command"); });
        assertFalse(SystemLook.dark());
        assertFalse(SystemLook.highContrast());
        assertFalse(SystemLook.reducedMotion());
    }

    @Test
    void eachIsAskedOnceUntilAskedAgain() {
        List<List<String>> asked = new ArrayList<>();
        SystemLook.probe(cmd -> {
            asked.add(cmd);
            return SystemLookAnswers.yes(cmd);
        });
        assertTrue(SystemLook.highContrast());
        assertTrue(SystemLook.highContrast());
        assertEquals(1, asked.size(), "asked once");
        SystemLook.askAgain();
        assertTrue(SystemLook.highContrast());
        assertEquals(2, asked.size());
    }
}
