package app.unichat.ui.settings;

import app.unichat.support.BridgeRefused;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What Networks says when saving Telegram's keys couldn't start it again. */
class NetworksPageTest {
    /** On a nearly full disk it said the keys apply next time Unichat opens, which wasn't so: it says why, as it was refused. */
    @Test
    void aRefusalIsShownAsItIsAndAnythingElseSaysTheKeysWait() {
        assertEquals("Queda poco espacio en el disco", NetworksPage.restartFailed(new BridgeRefused("Queda poco espacio en el disco")));
        assertEquals(I18n.t("settings.networks.telegramRestartFailed"), NetworksPage.restartFailed(new IOException("HTTP 502")));
    }
}
