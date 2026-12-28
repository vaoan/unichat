package app.unichat.ui.chats;

import app.unichat.service.ChatService;
import app.unichat.service.WindowViews;

import java.util.function.Consumer;

/** An info panel for a test, of {@code svc}'s own roles: its media from the window's timeline, its words and actions from its list. */
public final class InfoPanes {
    private InfoPanes() {}

    /** The panel of window {@code window}, its toasts said to {@code toast}. FX thread. */
    public static InfoPane of(ChatService svc, String window, Consumer<String> toast) {
        WindowViews views = WindowViews.ofItsOwn(svc);
        RowMenus menus = new RowMenus(views.list(window), new AskSheet(n -> { }, () -> { }, toast));
        return new InfoPane(svc, views.timeline(window), menus, () -> { }, toast);
    }
}
