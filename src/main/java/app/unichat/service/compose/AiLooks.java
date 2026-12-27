package app.unichat.service.compose;

import app.unichat.support.I18n;
import app.unichat.support.KeyNames;

/**
 * What each AI button says, as keys looked up each time they're shown: its id and icon, idle and cancelling, when
 * there's nothing to work on, and the line while it works (with the program's name).
 */
public record AiLooks(String id, String icon, String idleKey, String shortcut, String cancelKey, String nothingKey,
                      String workingKey) {
    /** ⌘I: a draft of a reply. */
    public static final AiLooks REPLY = new AiLooks("draft", "sparkle", "aiButton.draft", "I", "aiButton.draftCancel",
            "aiButton.draftNothing", "aiButton.draftWorking");
    /** ⌘O: what's written, corrected. */
    public static final AiLooks FIX = new AiLooks("fix", "spellcheck", "aiButton.fix", "O", "aiButton.fixCancel",
            "aiButton.fixNothing", "aiButton.fixWorking");

    public String idle() { return I18n.t(idleKey, KeyNames.key(shortcut)); }

    public String cancel() { return I18n.t(cancelKey); }

    public String nothing() { return I18n.t(nothingKey); }

    String working(String engine) { return I18n.t(workingKey, engine); }

    /** What it says while a draft looks [gaps] up on the web: those take the longest. */
    String searching(String engine) { return I18n.t("aiButton.searchingWeb", engine); }
}
