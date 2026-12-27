package app.unichat.ui.timeline;

import app.unichat.api.AiFailure;
import app.unichat.api.AiProgram;
import app.unichat.api.Assistant;
import app.unichat.api.Core;
import app.unichat.assist.Assistance;
import org.jspecify.annotations.Nullable;

/**
 * A stand-in for the AI on the core's side: learning how the person writes runs the core's own program, never one the
 * window hands over, so a test that wants to see it puts its writer in the core's {@link Assistance}.
 */
final class AiStandIn {
    private AiStandIn() {}

    /** Learning goes through {@code w} from now on; gives back the assistant it replaced, to put back after. */
    static Assistant learningWith(app.unichat.service.compose.AiWriter w) {
        Assistant was = Core.assistant();
        Core.use(new Assistance(() -> program(w)));
        return was;
    }

    static AiProgram program(app.unichat.service.compose.AiWriter w) {
        return new AiProgram() {
            @Override public @Nullable String write(String prompt) throws AiFailure { return w.write(prompt); }

            @Override public void cancel() { w.cancel(); }
        };
    }
}
