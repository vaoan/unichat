package app.unichat;

import app.unichat.cloud.CloudAccountsRole;
import app.unichat.cloud.PasskeyProbe;
import app.unichat.login.BrowserSignIns;
import app.unichat.settings.Settings;

import app.unichat.assist.WritingStyle;

import app.unichat.assist.Assistance;

import app.unichat.assist.AiSettings;

import app.unichat.autosave.LinkVideo;

import app.unichat.api.LinkVideos;

import app.unichat.service.Savings;

import app.unichat.autosave.AutoSave;

import app.unichat.voice.Recordings;

import app.unichat.video.GifVideos;

import app.unichat.stt.Transcripts;

import app.unichat.stt.SttSettings;

import app.unichat.api.Core;
import app.unichat.cloak.CloakJob;
import app.unichat.gif.GifProviders;
import app.unichat.server.LocalServer;
import app.unichat.server.LogFiles;
import app.unichat.server.TelegramKeys;
import app.unichat.update.UpdateChecker;

/** Hands the window the core's real roles ({@link Core}): at startup, before any window; tests start from the same. */
public final class CoreWiring {
    private CoreWiring() {}

    public static void useTheRealCore() {
        Core.use(UpdateChecker.get());
        Core.use(app.unichat.update.BridgeChecker.get());
        Core.use(CloakJob.get());
        Core.use(TelegramKeys.ROLE);
        Core.use(LocalServer.BRIDGES);
        Core.use(LogFiles.ROLE);
        Core.use(GifProviders.ROLE);
        Core.use(Transcripts.get());
        Core.use(SttSettings.ROLE);
        Core.use(Recordings.ROLE);
        Core.use(GifVideos.ROLE);
        Savings.use(AutoSave::of);
        Core.use(AiSettings.ROLE);
        Core.use(new Assistance());
        Core.use(WritingStyle.ROLE);
        Core.use(BrowserSignIns.ROLE);
        Core.use(CloudAccountsRole.ROLE);
        Core.use(PasskeyProbe.ROLE);
        Core.use(Settings.get());
        Core.use((LinkVideos) LinkVideo::of);
        app.unichat.autosave.LinkCookies.use(SessionCore::sharedSessions); // an Instagram or Facebook link saved with its bridge's session
        Core.use(app.unichat.service.KeyMap.ROLE);
    }
}
