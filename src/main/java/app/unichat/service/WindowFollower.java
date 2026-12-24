package app.unichat.service;

/**
 * A part of the core that follows a session's windows (what they show, their focus) while they listen to their lists
 * ({@link ListChanges}): told as each starts and stops listening, so it follows nothing while none does and never a
 * window that isn't this session's.
 */
interface WindowFollower {
    /** {@code window} listens to its list from now ({@code on}), or no longer. */
    void listening(String window, boolean on);

    /** The session ended: it follows nothing more. */
    void stop();
}
