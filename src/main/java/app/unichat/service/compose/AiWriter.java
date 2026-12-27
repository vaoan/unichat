package app.unichat.service.compose;

import app.unichat.api.AiFailure;
import org.jspecify.annotations.Nullable;

/** Writes a draft or a correction, or null if cancelled. Tests put their own in place of the real program. */
@FunctionalInterface
public interface AiWriter {
    @Nullable String write(String prompt) throws AiFailure;

    /** The same writer, allowed to search the web; the ones that can't search stay as they are. */
    default AiWriter searching() { return this; }

    default void cancel() { /* nothing by default */ }

    /** The core's own program ({@code readFolder}: a draft reads the person's files; a correction needs none). */
    static AiWriter real(boolean readFolder) {
        return real(readFolder, false);
    }

    private static AiWriter real(boolean readFolder, boolean web) {
        app.unichat.api.AiProgram program = app.unichat.api.Core.assistant().run(readFolder, web);
        return new AiWriter() {
            @Override public @Nullable String write(String prompt) throws AiFailure { return program.write(prompt); }

            @Override public void cancel() { program.cancel(); }

            @Override public AiWriter searching() { return web ? this : real(readFolder, true); }
        };
    }
}
