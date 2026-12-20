package app.unichat.api;

/** Where a voice note's transcript is. */
public sealed interface Transcript permits Transcript.Working, Transcript.Done, Transcript.Failed {
    /** {@code what}: "Transcribiendo…", the model's download progress… */
    record Working(String what) implements Transcript {}

    /** {@code text} is empty when nothing was said. */
    record Done(String text) implements Transcript {}

    record Failed(String error) implements Transcript {}
}
