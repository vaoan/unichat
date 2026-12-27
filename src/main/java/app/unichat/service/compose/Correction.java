package app.unichat.service.compose;

import app.unichat.api.AiProgram;

import app.unichat.api.Assistant;

import app.unichat.api.Core;

import app.unichat.api.AiFailure;

import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

/**
 * ⌘O's correction of a text, for what goes without the person reviewing it (a message already sent, one waiting to
 * be sent): the same prompt, and an answer that adds what the text didn't have isn't one ({@link Assistant#addsWhatWasntThere}).
 */
final class Correction {
    /** The corrected text, or why there's none (in the person's words). */
    record Result(@Nullable String text, @Nullable String failure) {}

    private Correction() {}

    /** The person's program as correcting runs it: no folder to read, no web. */
    static AiProgram program() {
        return Core.assistant().run(false, false);
    }

    /** Asks {@code writer} to correct {@code original}; on the caller's thread, for as long as the AI takes. */
    static Result of(AiProgram writer, String original) {
        try {
            String answer = writer.write(Core.assistant().fixPrompt(original, Core.style().text()));
            if (answer == null) return new Result(null, I18n.t("messageFix.noAnswer")); // stopped: it gives nothing
            String fixed = Core.assistant().keepWrapping(original, answer);
            if (Core.assistant().addsWhatWasntThere(original, fixed)) return new Result(null, I18n.t("messageFix.addsThings"));
            return new Result(fixed, null);
        } catch (AiFailure | RuntimeException e) {
            return new Result(null, Errors.message(e));
        }
    }
}
