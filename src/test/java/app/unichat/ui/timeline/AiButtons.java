package app.unichat.ui.timeline;

import app.unichat.api.Core;

/**
 * The AI's buttons shown or not, as the person would have them: the core's setting first (every window's look follows
 * it, so the next preference change keeps them), then this window's at once.
 */
public final class AiButtons {
    private AiButtons() {}

    /** Shown with {@code on}, in the core and in the window. */
    public static void show(boolean on) {
        Core.ai().setEnabled(on);
        AiReplyButton.SHOWN.set(on); // lesson-ok: ai-buttons-by-hand, the window's half of the core's setting
    }
}
