package app.unichat.api;

import org.jspecify.annotations.Nullable;

/** The AI program; tests use their own. */
@FunctionalInterface
public interface AiProgram {
    @Nullable String write(String prompt) throws AiFailure;

    /** The draft was cancelled: stop learning too. */
    default void cancel() { /* nothing by default */ }
}

