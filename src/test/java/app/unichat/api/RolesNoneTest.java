package app.unichat.api;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Each role's NONE, what a window sees before the app sets the core's: nothing offered, nothing started, nothing thrown. */
class RolesNoneTest {
    @Test
    void noUpdateIsPendingAndACheckSaysItFailed() throws Exception {
        assertNull(AppUpdates.NONE.pending());
        assertEquals(UpdateCheck.Outcome.FAILED, AppUpdates.NONE.checkNow().get().outcome());
        AppUpdates.NONE.dismiss(new Release("v1", "https://example.invalid"));
        AppUpdates.NONE.settingChanged();
        AppUpdates.NONE.addListener(r -> { });
        AppUpdates.NONE.removeListener(r -> { });
    }

    @Test
    void noPictureIsProtected() {
        ImageProtection p = ImageProtection.NONE;
        assertSame(Protection.IDLE, p.status());
        assertFalse(p.status().busy());
        assertFalse(p.start(Path.of("a.png"), Path.of("b.png"), ProtectionLevel.LIGHT, out -> { }));
        assertFalse(p.canInstall());
        assertFalse(p.installed());
        assertEquals(0, p.downloadMb());
        p.cancel();
        p.dismiss();
        p.addListener(() -> { });
        p.removeListener(() -> { });
    }

    @Test
    void protectingIsBusyOnlyWhileInstallingOrProtecting() {
        for (Protection.Phase phase : Protection.Phase.values()) {
            boolean busy = new Protection(phase, null, null, null, 0, 0, null).busy();
            assertEquals(phase == Protection.Phase.INSTALLING || phase == Protection.Phase.PROTECTING, busy, phase.name());
        }
    }

    @Test
    void noTelegramKeysAndNoneSavedButNoProblemToShow() {
        TelegramApiKeys k = TelegramApiKeys.NONE;
        assertEquals("", k.apiId());
        assertEquals("", k.apiHash());
        assertNull(k.problem("1", "2"));
        assertTrue(k.saved(), "nothing to ask for when there's no core to take them");
        k.save("1", "2");
    }

    @Test
    void noLocalServerNoLogsNoGifs() throws Exception {
        assertFalse(LocalBridges.NONE.available());
        LocalBridges.NONE.restartBridge("telegram");
        AppLogs.NONE.deleteOlderThan(Duration.ofDays(1));
        AppLogs.NONE.clearAll();
        assertEquals(List.of(), GifSearching.NONE.providers());
        assertEquals(0, GifSearching.NONE.active());
        assertEquals(List.of(), GifSearching.NONE.search("cat", 5));
        assertEquals(List.of(), GifSearching.NONE.trending(5));
        assertThrows(IOException.class, () -> GifSearching.NONE.download("https://example.invalid/a.gif", ".gif"));
    }

    @Test
    void aReleaseIsShownWithoutItsTagsV() {
        assertEquals("1.5.0", new Release("v1.5.0", "u").shown());
        assertEquals("1.5.0", new Release("1.5.0", "u").shown());
    }
}
