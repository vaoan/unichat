package app.unichat.ui.media;

import java.io.File;

/** "Guardar como…" answered by a test instead of the system's dialog (for tests outside this package), and put back after. */
public final class SaveAsChoice {
    private SaveAsChoice() {}

    /** Every save from now on goes to {@code file}, as if the person chose it in the dialog. */
    public static void answer(File file) {
        MediaSaver.choosing((owner, suggested) -> file);
    }

    /** The system's dialog again. */
    public static void dialog() {
        MediaSaver.choosing(MediaSaver.DIALOG);
    }
}
