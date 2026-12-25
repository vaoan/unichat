package app.unichat.login;

import app.unichat.api.CookieTxtResult;

import app.unichat.api.BrowserSession;

import app.unichat.Present;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CookieLoginTest {
    @Test
    void cookieNetworksAreRecognised() {
        for (Network n : List.of(Network.INSTAGRAM, Network.MESSENGER, Network.X,
                Network.LINKEDIN, Network.GOOGLE_MESSAGES)) {
            assertTrue(CookieLogin.isCookieNetwork(n), n.name());
        }
        for (Network n : List.of(Network.WHATSAPP, Network.TELEGRAM, Network.SIGNAL, Network.DISCORD)) {
            assertFalse(CookieLogin.isCookieNetwork(n), n.name());
        }
    }

    @Test
    void sampleCookiesTxtIsOk() throws Exception {
        Path f = Path.of(getClass().getResource("/app/unichat/login/sample-cookies.txt").toURI());
        CookieTxtResult r = CookieLogin.fromCookieTxt(f, app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM));
        assertEquals(CookieTxtResult.Kind.OK, r.kind());
        assertTrue(Present.of(r.cookies()).complete());
    }

    @Test
    void incompleteCookiesTxtReportsMissing() throws Exception {
        Path f = Files.createTempFile("cookies", ".txt");
        try {
            Files.writeString(f, ".instagram.com\tTRUE\t/\tTRUE\t0\tcsrftoken\tT\n");
            CookieTxtResult r = CookieLogin.fromCookieTxt(f, app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM));
            assertEquals(CookieTxtResult.Kind.MISSING, r.kind());
            assertEquals(List.of("sessionid"), r.missing());
        } finally {
            Files.deleteIfExists(f);
        }
    }

    @Test
    void unreadableFileIsError() {
        CookieTxtResult r = CookieLogin.fromCookieTxt(Path.of("no-such-file.txt"), app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM));
        assertEquals(CookieTxtResult.Kind.ERROR, r.kind());
        assertFalse(Present.of(r.message()).isBlank());
    }

    @Test
    void findBrowserSessionsIsEmptyWithoutBrowsers() throws Exception {
        Path empty = Files.createTempDirectory("unichat-roots");
        String prev = System.getProperty("unichat.browserRoots");
        System.setProperty("unichat.browserRoots", empty.toString());
        try {
            List<BrowserSession> r = CookieLogin.findBrowserSessions(app.unichat.api.CookieSpec.forNetwork(Network.INSTAGRAM)).get();
            assertTrue(r.isEmpty());
        } finally {
            if (prev == null) System.clearProperty("unichat.browserRoots");
            else System.setProperty("unichat.browserRoots", prev);
            Files.deleteIfExists(empty);
        }
    }
}
