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
        assertNull(p.start(Path.of("a.png"), Path.of("b.png"), ProtectionLevel.LIGHT).getNow(Path.of("x")));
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
        t.request("demo://a.ogg");
        t.requestAhead("demo://a.ogg");
        assertNull(t.await("demo://a.ogg", Duration.ofMillis(1)));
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

    @Test
    void noAiNoStyleNoDrafts() throws Exception {
        AiPreferences a = AiPreferences.NONE;
        assertFalse(a.enabled());
        assertEquals(List.of(), a.programs());
        assertEquals("X", a.programLabel("X"));
        assertEquals("", a.program());
        assertFalse(a.programInstalled());
        assertEquals("", a.instructions());
        assertFalse(a.hearVoiceNotes());
        assertFalse(a.learnStyle());
        assertEquals(FixMode.OFF, a.fixMode());
        assertFalse(a.keepThread());
        assertEquals(ReadyTone.OFF, a.readyTone());
        assertEquals(0, a.readyVolume());
        assertNull(a.folder());
        a.setEnabled(true);
        a.setProgram("CLAUDE");
        a.setInstructions("x");
        a.setHearVoiceNotes(true);
        a.setLearnStyle(true);
        a.setFixMode(FixMode.BEFORE);
        a.setKeepThread(true);
        a.setReadyTone(ReadyTone.BELL);
        a.setReadyVolume(50);
        a.setFolder(Path.of("x"));
        a.playReady();
        assertFalse(a.enabled(), "kept nowhere");

        StyleStore s = StyleStore.NONE;
        assertEquals("", s.text());
        assertEquals(0, s.pendingCount());
        assertFalse(s.undoLast());
        assertNull(s.lastLearned());
        assertEquals(List.of(), s.examples("c", 3));
        s.save("x");
        s.forget();
        s.addCorrection(new StyleCorrection("a", "b"));
        s.writtenByAi("a");

        Assistant ai = Assistant.NONE;
        assertThrows(AiFailure.class, () -> ai.run(false, false).write("hi"));
        assertEquals("idea", ai.replyPrompt(List.of(), null, "idea", java.util.Map.of(), "", List.of()));
        assertEquals("t", ai.fixPrompt("t"));
        assertEquals("t", ai.editPrompt(List.of(), new app.unichat.model.Message("m", "c", "s", "Yo", true, java.time.Instant.EPOCH), "t",
                java.util.Map.of(), "", List.of()));
        assertEquals("b", ai.keepWrapping("a", "b"));
        assertFalse(ai.addsWhatWasntThere("a", "b"));
        assertEquals(List.of(), ai.voiceNotesToHear(List.of(), null));
        assertFalse(ai.hasGaps("x"));
        assertNull(ai.firstGap("x"));
        ai.learn("c", List.of());
        DraftTracker d = ai.drafts();
        d.drafted("c", "draft");
        d.forget("c");
        assertNull(d.corrected("c", "draft", List.of()));
    }

    @Test
    void noBrowserToSignInWith() throws Exception {
        BrowserSignIn b = BrowserSignIn.NONE;
        app.unichat.model.Network n = app.unichat.model.Network.INSTAGRAM;
        assertFalse(b.isCookieNetwork(n));
        assertEquals(List.of(), b.findSessions(CookieSpec.forNetwork(n)).get());
        assertEquals(CookieTxtResult.Kind.ERROR, b.fromCookieTxt(Path.of("c.txt"), CookieSpec.forNetwork(n)).kind());
        assertNull(b.chromeFor(n));
        BrowserSignIn.ChromeRun run = b.chrome(n, new BridgeSignIn.CookieParams("https://example.invalid", null, List.of(), null, null), Path.of("chrome"));
        assertNull(run.run());
        run.cancel();
    }

    @Test
    void noCloudAccountToConnect() {
        CloudAccounts a = CloudAccounts.NONE;
        assertNull(a.saved());
        a.forget();
        a.setSettings(true);
        a.setMedia(true);
        assertFalse(a.settings());
        assertFalse(a.media());
        assertThrows(java.util.concurrent.ExecutionException.class, () -> a.connect(CloudService.OTHER, "https://x", "u", "p").get());
        assertThrows(IOException.class, () -> a.signIn(CloudService.PCLOUD, "k", u -> { }, () -> { }));
        assertEquals("", a.appKey(CloudService.PCLOUD));
        assertEquals("", a.redirect(CloudService.PCLOUD));
        assertNull(a.keyPage(CloudService.DROPBOX));
        assertEquals(0, a.port());
    }

    @Test
    void noPasskeyProbe() {
        PasskeyProbing p = PasskeyProbing.NONE;
        assertFalse(p.asked());
        assertEquals(Path.of(""), p.file());
        assertThrows(java.util.concurrent.ExecutionException.class, () -> p.run(u -> { }, s -> { }).get());
    }
}
