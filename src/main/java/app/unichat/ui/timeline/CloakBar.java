package app.unichat.ui.timeline;

import app.unichat.api.Bars.TaskAction;
import app.unichat.ui.Icons;
import app.unichat.ui.TaskBar;
import javafx.scene.control.Button;

/**
 * On top of the window while a picture is being protected (and Mist installed the first time), like the upload bar:
 * which picture and how hard, how far, the time left and a way to stop it; a failure stays until closed. What it says
 * is the core's ({@code service/Tasks}), which takes a finished one off: the upload bar shows it going.
 */
public final class CloakBar extends TaskBar {
    public CloakBar() {
        super("cloak-bar");
        what.setWrapText(true); // a long name at a big text size takes two lines rather than losing its end
        stage.setWrapText(true);
    }

    /** A cross, its words as its tip. */
    @Override
    protected Button button(TaskAction a) {
        return Icons.iconButton(Icons.CLOSE, a.label(), null);
    }

    /** The whole bar says it. */
    @Override
    protected void speak(String a11y) {
        setAccessibleText(a11y);
    }
}
