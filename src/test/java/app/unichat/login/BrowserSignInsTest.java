package app.unichat.login;

import app.unichat.api.CookieTxtResult;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window's browser sign-in is this package's: the same networks, the same files, Chrome only where it helps. */
class BrowserSignInsTest {
    @Test
    void aNetworkThatDoesntUseCookiesFindsNoneAndTakesNoFile(@TempDir Path dir) throws Exception {
        assertFalse(BrowserSignIns.ROLE.isCookieNetwork(Network.TELEGRAM));
        assertEquals(List.of(), BrowserSignIns.ROLE.findSessions(Network.TELEGRAM).get());
        CookieTxtResult r = BrowserSignIns.ROLE.fromCookieTxt(dir.resolve("cookies.txt"), Network.TELEGRAM);
        assertEquals(CookieTxtResult.Kind.ERROR, r.kind());
    }

    @Test
    void aCookieNetworksFileThatIsntThereCantBeRead(@TempDir Path dir) {
        assertTrue(BrowserSignIns.ROLE.isCookieNetwork(Network.INSTAGRAM));
        assertEquals(CookieTxtResult.Kind.ERROR, BrowserSignIns.ROLE.fromCookieTxt(dir.resolve("none.txt"), Network.INSTAGRAM).kind());
    }

    @Test
    void chromeOnlyWhereItHelps() {
        assertNull(BrowserSignIns.ROLE.chromeFor(Network.INSTAGRAM));
        assertEquals(ChromeLogin.findChrome(), BrowserSignIns.ROLE.chromeFor(Network.LINKEDIN));
    }
}
