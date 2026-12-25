package app.unichat;

import app.unichat.api.Core;
import app.unichat.api.CookieSpec;
import app.unichat.login.BrowserSignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each test's real core reads none of the person's browsers: a sign-in a test starts never opens their cookies, nor asks
 * the keychain for them (a prompt on their screen, a process waiting ten minutes for nobody).
 */
class RealCoreRolesTest {
    @Test
    void thePersonsBrowsersAreNeverRead() throws Exception {
        assertNotSame(BrowserSignIns.ROLE, Core.browserSignIn());
        assertEquals(List.of(), Core.browserSignIn().findSessions(CookieSpec.forNetwork(Network.INSTAGRAM)).get());
        assertEquals(List.of(), Core.browserSignIn().findSessions(CookieSpec.forNetwork(Network.X)).get());
        assertNull(Core.browserSignIn().chromeFor(Network.LINKEDIN));
        assertNull(Core.browserSignIn().installedChrome());
    }

    @Test
    void whatIsntThePersonsStaysReal() {
        for (Network n : Network.values()) assertEquals(BrowserSignIns.ROLE.isCookieNetwork(n), Core.browserSignIn().isCookieNetwork(n), n.name());
        assertTrue(Core.browserSignIn().isCookieNetwork(Network.INSTAGRAM));
    }
}
