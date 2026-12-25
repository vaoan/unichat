package app.unichat.login;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.CookieSpec;
import app.unichat.api.CookieTxtResult;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window's browser sign-in is this package's: the same networks, the same files, Chrome only where it helps. */
class BrowserSignInsTest {
    @Test
    void aNetworkThatDoesntUseCookiesIsntOne() {
        assertFalse(BrowserSignIns.ROLE.isCookieNetwork(Network.TELEGRAM));
    }

    @Test
    void aCookieNetworksFileThatIsntThereCantBeRead(@TempDir Path dir) {
        assertTrue(BrowserSignIns.ROLE.isCookieNetwork(Network.INSTAGRAM));
        assertEquals(CookieTxtResult.Kind.ERROR, BrowserSignIns.ROLE.fromCookieTxt(dir.resolve("none.txt"), CookieSpec.forNetwork(Network.INSTAGRAM)).kind());
    }

    @Test
    void chromeOnlyWhereItHelps() {
        assertNull(BrowserSignIns.ROLE.chromeFor(Network.INSTAGRAM));
        assertEquals(ChromeLogin.findChrome(), BrowserSignIns.ROLE.chromeFor(Network.LINKEDIN));
    }

    @Test
    void aSpecsFileThatIsntThereCantBeRead(@TempDir Path dir) {
        CookieSpec spec = CookieSpec.forNetwork(Network.INSTAGRAM);
        assertEquals(CookieTxtResult.Kind.ERROR, BrowserSignIns.ROLE.fromCookieTxt(dir.resolve("none.txt"), spec).kind());
    }

    @Test
    void chromeRunsWithItsOwnProfileInTheCacheAndCanBeCancelledBeforeItStarts() {
        BrowserSignIn.ChromeRun run = BrowserSignIns.ROLE.chrome(Network.LINKEDIN,
                new BridgeSignIn.CookieParams("https://www.linkedin.com/login", null, List.of(), null, null), Path.of("no-chrome"));
        assertInstanceOf(ChromeLogin.class, run);
        run.cancel(); // never started: nothing to stop, nothing opened
    }
}
