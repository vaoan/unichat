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

    @Test
    void noTranscriptsNoSpeechSettings() throws Exception {
        Transcription t = Transcription.NONE;
        assertNull(t.state("demo://a.ogg"));
        assertNull(t.state(null));
        t.request("demo://a.ogg", () -> { throw new AssertionError("never fetched"); });
        t.requestAhead("demo://a.ogg", () -> { throw new AssertionError("never fetched"); });
        assertNull(t.await("demo://a.ogg", () -> { throw new AssertionError("never fetched"); }, Duration.ofMillis(1)));
        t.addListener(() -> { });
        t.removeListener(() -> { });
        SpeechSettings s = SpeechSettings.NONE;
        assertEquals(SpeechEngine.WHISPER, s.engine());
        assertEquals(SpeechModel.SMALL, s.model());
        assertFalse(s.modelInstalled());
        assertFalse(s.whisperBundled());
        assertEquals("", s.command());
        s.setEngine(SpeechEngine.CUSTOM);
        s.setModel(SpeechModel.BASE);
        assertEquals(SpeechEngine.WHISPER, s.engine(), "kept nowhere");
    }

    @Test
    void noMicrophoneSaysSoAndNoGifIsConverted() {
        assertThrows(IOException.class, VoiceNotes.NONE::record);
        assertFalse(VoiceNotes.NONE.enhancerOn());
        VoiceNotes.NONE.setEnhancerOn(true);
        GifConversion g = GifConversion.NONE;
        assertFalse(g.on());
        assertEquals(GifConversion.NO_LIMIT, g.longestSeconds());
        assertEquals(10, g.maxMb());
        assertEquals(720, g.largestSide());
        g.setOn(true);
        g.setLongestSeconds(10);
        g.setMaxMb(8);
        g.setLargestSide(320);
        assertFalse(g.on(), "kept nowhere");
        assertFalse(g.is(new app.unichat.model.Message("m", "c", "s", null, false, java.time.Instant.EPOCH)));
    }

    @Test
    void noLinkVideoIsDownloaded() {
        assertTrue(LinkVideos.NONE.of("https://example.invalid/reel").isCompletedExceptionally());
    }
}
