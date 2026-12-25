package app.unichat.ui.chats;

import app.unichat.ui.TaskBar;
import javafx.scene.AccessibleRole;

/**
 * On top of the window while what rested wakes (archived Discord servers and channels): chats catching up, N of M; a
 * server opened in the archive receiving everything again; a catch-up that couldn't finish; then "Al día" for a few
 * seconds. What it says, and for how long, is the core's ({@code service/Tasks}). Reachable with Tab, and a screen
 * reader says it all.
 */
public final class RestBar extends TaskBar {
    public RestBar() {
        super("rest-bar");
        stage.setWrapText(true);
        what.setWrapText(true);
        setFocusTraversable(true);
        setAccessibleRole(AccessibleRole.TEXT);
    }

    /** The whole bar says it, where Tab reaches it. */
    @Override
    protected void speak(String a11y) {
        setAccessibleText(a11y);
    }
}
