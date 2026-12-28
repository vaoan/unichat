package app.unichat.api;

import app.unichat.support.I18n;

import java.io.IOException;

/** Voice notes from this computer's microphone, recorded by the core. */
@CoreOnly
public interface VoiceNotes {
    /** No microphone: until the app sets the real one, and in tests. */
    VoiceNotes NONE = new VoiceNotes() {
        @Override public Recording record() throws IOException { throw new IOException(I18n.t("composer.micFailed")); }
        @Override public boolean enhancerOn() { return false; }
        @Override public void setEnhancerOn(boolean on) { /* kept nowhere */ }
    };

    /** A recording ready to start; opening the microphone can wait for the system's permission question. */
    Recording record() throws IOException;

    /** Whether voice notes are cleaned of noise before they go. */
    boolean enhancerOn();

    void setEnhancerOn(boolean on);
}
