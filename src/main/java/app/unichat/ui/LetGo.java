package app.unichat.ui;

/** What a view stops listening to in its core, when the core may already be gone (its window ending after it). */
public final class LetGo {
    private LetGo() {}

    /** Runs {@code stop}; a core already gone has nothing to stop, and that is only said, never thrown. */
    public static void quietly(String what, Runnable stop) {
        try {
            stop.run();
        } catch (RuntimeException gone) {
            System.err.println(what + " not let go: " + gone);
        }
    }
}
