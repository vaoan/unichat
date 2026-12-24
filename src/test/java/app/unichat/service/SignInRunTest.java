package app.unichat.service;

import app.unichat.api.SignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What every run takes from a press: only what its screen offers, one at a time, and closing Chrome while it's open. */
class SignInRunTest {
    private static SignIns.View offering(SignIns.Choice... choices) {
        return new ViewText(Network.INSTAGRAM).botCookies("", List.of(choices), "", false, null);
    }

    private static SignIns.Choice choice(String id, boolean enabled) {
        return new SignIns.Choice(id, id, "", SignIns.Look.PRIMARY, enabled, false, "", id, "");
    }

    @Test
    void onlyWhatTheScreenOffersOneAtATime() {
        SignIns.View v = offering(choice("here", true), choice("off", false), choice(SignInRun.CANCEL, true));
        assertTrue(SignInRun.mayPress("here", v, false));
        assertFalse(SignInRun.mayPress("here", v, true), "something else is on its way");
        assertFalse(SignInRun.mayPress("off", v, false), "not enabled");
        assertFalse(SignInRun.mayPress("gone", v, false), "not offered");
        assertTrue(SignInRun.mayPress(SignInRun.CANCEL, v, true), "closing Chrome while it's open");
        assertFalse(SignInRun.mayPress(SignInRun.CANCEL, v, false), "nothing to close");
        assertFalse(SignInRun.mayPress(SignInRun.CANCEL, offering(choice("here", true)), true), "not offered");
    }
}
