package app.unichat.api;

/** Whether, and when, what's sent from the message box is corrected by itself. */
public enum FixMode {
    /** As written. */
    OFF,
    /** It goes at once and is edited once corrected (many networks mark it as edited). */
    AFTER,
    /** It waits in its chat's queue while corrected, then goes corrected (the person can cancel or send it as is). */
    BEFORE
}

