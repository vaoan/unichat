package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.MenuItem;
import app.unichat.api.MenuItem.Ask;
import javafx.scene.control.ContextMenu;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The menus of the window's list as the core offers them ({@link ChatList#menu}): drawn, and each item chosen told back
 * ({@link ChatList#act}), its question asked first in {@code asks}, a refusal said.
 */
public record RowMenus(ChatList list, AskSheet asks) {
    /** Row {@code rowId}'s menu, or null when it has none; the focus goes to {@code after} when a question it asks closes. */
    public @Nullable ContextMenu menu(String rowId, Runnable after) {
        List<MenuItem> items = list.menu(rowId);
        return items.isEmpty() ? null : ChatMenus.of(items, i -> choose(rowId, i, after));
    }

    /** Item {@code item} of row {@code rowId}'s menu chosen: its question first, if it asks one, then the core does it. */
    public void choose(String rowId, MenuItem item, Runnable after) {
        Ask ask = item.ask();
        if (ask != null) {
            asks.ask(ask, text -> list.act(rowId, item.id(), text), after);
            return;
        }
        var _ = list.act(rowId, item.id(), "").whenComplete((v, e) -> {
            if (e != null) asks.say(e);
        });
    }

    /**
     * Row {@code rowId}'s item {@code itemId} (in a submenu too), chosen as from its menu now (a key for it): nothing when
     * it isn't offered. Whether it was.
     */
    public boolean chooseById(String rowId, String itemId, Runnable after) {
        MenuItem i = MenuItem.find(list.menu(rowId), itemId);
        if (i == null || !i.enabled()) return false;
        choose(rowId, i, after);
        return true;
    }
}
