package app.unichat.ui.chats;

import app.unichat.api.WindowState;
import app.unichat.api.WindowState.View;
import app.unichat.ui.KeptPlace;


/**
 * The chat list's place as the core keeps it ({@link WindowState}): which list and what was searched, told as it
 * changes and put back when a view is built. Only the list and the search are the core's: a network or account chosen
 * in the rail (and the unread filter over any list but the inbox) is the window's own, gone with the view.
 */
public final class KeptView {
    private KeptView() {}

    /** The core's name for the list {@code f} shows ({@code folders}: the folders cover it). */
    static View toCore(ChatFilter f, boolean folders) {
        if (folders) return View.FOLDERS;
        return switch (f.view()) {
            case INBOX -> f.unreadOnly() ? View.UNREAD : View.INBOX;
            case FAVORITES -> View.FAVORITES;
            case LOW_PRIORITY -> View.LOW_PRIORITY;
            case ARCHIVE -> View.ARCHIVED;
        };
    }

    /** The filter that shows the core's list {@code v}; the folders are opened apart ({@link ChatListPane#showFolders}). */
    static ChatFilter toWindow(View v) {
        return switch (v) {
            case INBOX, FOLDERS -> ChatFilter.DEFAULT;
            case UNREAD -> ChatFilter.DEFAULT.withUnreadOnly(true);
            case FAVORITES -> ChatFilter.DEFAULT.withView(ChatFilter.View.FAVORITES);
            case LOW_PRIORITY -> ChatFilter.DEFAULT.withView(ChatFilter.View.LOW_PRIORITY);
            case ARCHIVED -> ChatFilter.DEFAULT.withView(ChatFilter.View.ARCHIVE);
        };
    }

    /** Puts {@code pane} on the list and search of {@code place}. */
    public static void put(ChatListPane pane, WindowState.Place place) {
        if (place.view() == View.FOLDERS) pane.showFolders();
        else pane.goTo(toWindow(place.view()));
        if (!place.search().isEmpty()) pane.searchFor(place.search());
    }

    /** Tells {@code core} each list and search {@code pane} goes to from now on. */
    public static void follow(ChatListPane pane, KeptPlace core) {
        Runnable told = () -> {
            ChatFilter f = pane.filterProperty().get();
            core.list(toCore(f, pane.foldersOpen()), f.query());
        };
        pane.filterProperty().addListener((o, a, f) -> told.run());
        pane.foldersOpenProperty().addListener((o, a, open) -> told.run());
    }
}
