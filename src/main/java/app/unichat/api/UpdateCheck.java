package app.unichat.api;

import org.jspecify.annotations.Nullable;

/** What a check for a new version found: {@code release} is the latest (null when it {@link Outcome#FAILED}). */
public record UpdateCheck(Outcome outcome, @Nullable Release release) {
    public enum Outcome { UP_TO_DATE, NEWER, FAILED }
}
