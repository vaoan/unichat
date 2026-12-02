package app.unichat.autosave;

import org.jspecify.annotations.Nullable;

/**
 * What a message said, as one of the person's computers kept it ({@link TextLog}): the text and the machine whose folder
 * it came from ({@code texts/<machine>/}), null for this computer's own.
 */
public record KeptLine(SavedText text, @Nullable String machine) {}
