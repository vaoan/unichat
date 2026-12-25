package app.unichat.ui.chats;

import app.unichat.ui.TaskBar;

/**
 * On top of the window while a chat's past is being explored, like the upload bar: which chat (a link to it), what it's
 * doing and how far (the same words as its options), and "Detener". The options can be closed meanwhile. What it says
 * is the core's ({@code service/Tasks}).
 */
public final class ExploreBar extends TaskBar {
    public ExploreBar() {
        super("explore-bar");
        stage.setWrapText(true);
    }
}
