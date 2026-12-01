package app.unichat.ui.desktop;

import app.unichat.service.SignInOutcome.State;
import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotifierTest {
    @Test
    void theIconCarriesARingWhileSavingAndIsItselfOtherwise() {
        BufferedImage icon = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
        assertSame(icon, Notifier.withProgress(icon, Double.NaN), "nothing going on: as it is");
        BufferedImage half = Notifier.withProgress(icon, 0.5);
        assertNotEquals(0, half.getRGB(4, 24) >>> 24, "the ring, in the lower left corner");
        assertEquals(0, half.getRGB(28, 4) >>> 24, "the rest of the icon untouched");
        assertNotEquals(0, Notifier.withProgress(icon, -1).getRGB(8, 18) >>> 24, "still unknown: a ring too");
    }

    @Test
    void aSignInFromTheVaultThatNeedsThePersonIsAlwaysToldASuccessOnlyWithNotices() {
        for (boolean on : new boolean[] {true, false}) {
            assertTrue(Notifier.tellsSharedSignIn(State.FAILED, on), "a failure, notices " + on);
            assertTrue(Notifier.tellsSharedSignIn(State.NEEDS_PIN, on), "a PIN to type, notices " + on);
            assertFalse(Notifier.tellsSharedSignIn(State.SIGNING_IN, on), "under way, notices " + on);
        }
        assertTrue(Notifier.tellsSharedSignIn(State.SIGNED_IN, true));
        assertFalse(Notifier.tellsSharedSignIn(State.SIGNED_IN, false));
    }
}
