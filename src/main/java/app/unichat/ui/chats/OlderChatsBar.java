package app.unichat.ui.chats;

import app.unichat.ui.TaskBar;
import javafx.scene.AccessibleRole;

/**
 * On top of the window while "Load older chats" runs: the network, its stage (restarting its bridge, asking, chats
 * arriving: N new), N of M networks; then each network's answer for a few seconds. What it says, and for how long, is
 * the core's ({@code service/Tasks}). Reachable with Tab, and a screen reader says it all.
 */
public final class OlderChatsBar extends TaskBar {
    public OlderChatsBar() {
        super("older-chats-bar");
        what.setWrapText(true);
        stage.setWrapText(true);
        setFocusTraversable(true);
        setAccessibleRole(AccessibleRole.TEXT);
    }

    /** The whole bar says it, where Tab reaches it. */
    @Override
    protected void speak(String a11y) {
        setAccessibleText(a11y);
    }
}
