package app.unichat.support;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every test runs under {@link PlainLook} (META-INF/services): asked how to look, the computer running it isn't. */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlainLookTest {
    @Test
    @Order(1)
    void theComputerRunningATestIsNeverAskedHowToLook() {
        SystemLook.askAgain();
        assertFalse(SystemLook.reducedMotion());
        assertFalse(SystemLook.dark());
        assertFalse(SystemLook.highContrast());
        assertEquals(3, PlainLook.ASKED.size(), "asked PlainLook, not the computer: " + PlainLook.ASKED);
    }

    /** What a test before left (here: a computer that wants less motion) never reaches the next class's {@code @BeforeAll}. */
    @Test
    @Order(2) // the last of this class's own, just before its nested class
    void aTestLeavesAComputerThatWantsLessMotion() {
        SystemLook.probe(SystemLookAnswers::yes);
        assertTrue(SystemLook.reducedMotion(), "left as it is");
    }

    @Nested
    class AClassThatDrawsBeforeItsTests {
        private static boolean reducedAtStart;

        @BeforeAll
        static void drawn() {
            reducedAtStart = SystemLook.reducedMotion();
        }

        @Test
        void sawNoParticularLookBeforeItsTests() {
            assertFalse(reducedAtStart, "its @BeforeAll heard the computer a test before left");
        }
    }
}
