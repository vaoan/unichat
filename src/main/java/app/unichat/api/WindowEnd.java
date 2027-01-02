package app.unichat.api;

/**
 * Why a window goes, as whoever knows it says it: the window for what the person did there, the core for what it
 * decided. Each reason's {@link #why} is the log's words (English, fixed): nothing of the person's is ever in them.
 */
public enum WindowEnd {
    /** The person closed the window: its close button, Alt+F4, the window's menu. */
    CLOSED("the person closed it (its close button, Alt+F4)"),
    /** The person quit the whole Unichat from the window: its menu's Quit, ⌘Q, the Dock (macOS logging out asks the same). */
    QUIT("the person quit Unichat from it (Quit in its menu, ⌘Q or the Dock; macOS logging out asks the same)"),
    /** The core asked the window to quit the whole Unichat: Quit in the tray (or in another window). */
    CORE_QUIT("the core asked it to quit Unichat (Quit in the tray or in another window)"),
    /** Unichat starts again by itself ({@code Recovery}: out of memory, the window stopped answering). */
    RESTART("Unichat starts again by itself (the Recovery line before this one says why)"),
    /** The system ended the window's program with nothing said before: shutting down, logging off, an installer, a signal. */
    SYSTEM("the system ended its program (shutting down, logging off, an installer or a signal)"),
    /** The core the window spoke to stopped, or is ending and lets its windows go. */
    CORE_GONE("its core stopped"),
    /** A snapshot's run ended the window, its picture taken. */
    DONE("its snapshot run is done");

    private final String why;

    WindowEnd(String why) {
        this.why = why;
    }

    /** Why, in the log's words. */
    public String why() { return why; }
}
