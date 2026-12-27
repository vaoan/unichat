package app.unichat.cloud;

import app.unichat.settings.Settings;
import app.unichat.support.Seen;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Whether the settings and choices are as the account has them: only once a round of the session got past them, or
 * found no account. What acts on a choice that may have changed elsewhere (an archived server's rooms removed) waits.
 */
class CloudSettingsHeardTest {
    @TempDir Path dir;
    private FakeDav account;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;
    private VaultComputer desk;

    @BeforeEach
    void start() throws Exception {
        Seen.reset(true);
        account = new FakeDav("u", "p");
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
        desk = new VaultComputer(account, dir, "desk");
    }

    @AfterEach
    void stop() {
        desk.cloud.stop();
        Seen.reset(true);
        account.close();
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    @Test
    void heardOnceARoundGotPastThem() throws Exception {
        assertFalse(desk.cloud.settingsHeard(), "no round yet");
        desk.round();
        assertTrue(desk.cloud.settingsHeard());
    }

    @Test
    void heardWithNoAccount() throws Exception {
        desk.connected = false;
        desk.round();
        assertTrue(desk.cloud.settingsHeard());
    }

    @Test
    void notHeardWhileTheAccountCantBeReached() throws Exception {
        account.close();
        desk.round();
        assertFalse(desk.cloud.settingsHeard(), "a choice made elsewhere may not be here");
    }
}
