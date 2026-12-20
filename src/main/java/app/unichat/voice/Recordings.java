package app.unichat.voice;

import app.unichat.api.Recording;
import app.unichat.api.VoiceNotes;
import app.unichat.settings.Settings;

import java.io.IOException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.Callable;

/** The window's voice notes: each recorded from {@code microphone} into the media cache. */
public final class Recordings implements VoiceNotes {
    /** From this computer's microphone. */
    public static final Recordings ROLE = new Recordings(Microphone::open);

    private final Callable<PcmSource> microphone;

    public Recordings(Callable<PcmSource> microphone) {
        this.microphone = microphone;
    }

    @Override
    public Recording record() throws IOException {
        PcmSource source;
        try {
            source = microphone.call();
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e.getMessage(), e);
        }
        Path file = Settings.get().cacheDir().resolve("media").resolve("voice-" + UUID.randomUUID() + ".ogg");
        return new VoiceRecorder(source, file);
    }

    @Override public boolean enhancerOn() { return VoiceEnhancer.enabled(); }

    @Override public void setEnhancerOn(boolean on) { VoiceEnhancer.setEnabled(on); }
}
