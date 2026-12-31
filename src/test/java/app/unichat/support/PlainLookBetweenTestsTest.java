package app.unichat.support;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What one test (or the machine) made {@link SystemLook} answer never reaches the next: {@link PlainLook} starts each at "no". */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PlainLookBetweenTestsTest {
    @Test
    @Order(1)
    void aComputerThatWantsEverythingIsHeardInItsOwnTest() {
        assertFalse(SystemLook.reducedMotion(), "starts at no");
        SystemLook.probe(SystemLookAnswers::yes); // a computer asking for more contrast; left as it is
        assertTrue(SystemLook.highContrast());
    }

    @Test
    @Order(2)
    void theNextTestStartsWithEveryAnimationOnInALightTheme() {
        assertFalse(SystemLook.reducedMotion());
        assertFalse(SystemLook.dark());
        assertFalse(SystemLook.highContrast());
    }
}
