package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.time.Duration;

/** Voice notes to text, on this computer: each note's transcript, asked for and told as it moves. */
public interface Transcription {
    /** Never transcribes: until the app sets the real one, and in tests. */
    Transcription NONE = new Transcription() {
        @Override public @Nullable Transcript state(@Nullable String mediaUrl) { return null; }
        @Override public void addListener(Runnable l) { /* never changes */ }
        @Override public void removeListener(Runnable l) { /* never changes */ }
        @Override public void request(String mediaUrl) { /* nothing to do it */ }
        @Override public void requestAhead(String mediaUrl) { /* nothing to do it */ }
        @Override public @Nullable String await(String mediaUrl, Duration timeout) { return null; }
    };

    /** Null when this audio was never transcribed. */
    @Nullable Transcript state(@Nullable String mediaUrl);

    /** Hears every change of any transcript, on any thread. */
    void addListener(Runnable l);

    void removeListener(Runnable l);

    /** Starts transcribing unless it's done or under way; the core downloads the note when its turn comes. */
    void request(String mediaUrl);

    /** {@link #request}, ahead of being needed (a draft will want it); a note that failed isn't tried again here. */
    void requestAhead(String mediaUrl);

    /**
     * What {@code mediaUrl} says, transcribing it first if needed. Blocking; null if it fails or isn't done within
     * {@code timeout} (it carries on, and the next ask finds it).
     */
    @Nullable String await(String mediaUrl, Duration timeout) throws InterruptedException;
}
