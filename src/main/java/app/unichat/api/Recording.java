package app.unichat.api;

import app.unichat.model.VoiceNote;

import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.function.DoubleConsumer;

/** A voice note being recorded from the microphone: started once, then sent ({@link #stop}) or thrown away. */
public interface Recording {
    /** The longest a note records: one left running by mistake doesn't go on for ever. */
    long LONGEST_MS = 15 * 60_000;

    void start();

    long durationMs();

    /** How loud it is now, 0 to 1. */
    double level();

    /** Whether anything but pure silence has come. */
    boolean anySound();

    /** Ends it and writes the file. Blocking, briefly. */
    VoiceNote stop() throws IOException, InterruptedException;

    /** Ends it and leaves nothing behind. */
    void cancel() throws IOException, InterruptedException;

    /**
     * {@code note} cleaned of noise when that's on; {@code installing} hears the cleaner's download, {@code failed} that
     * it couldn't, and the note goes as it was. A future, so the two are let go when it ends.
     */
    CompletableFuture<VoiceNote> improve(VoiceNote note, DoubleConsumer installing, Runnable failed);

    /** The uncompressed copy kept for {@link #improve}, once it's no longer needed. */
    void deleteRaw() throws IOException;
}
