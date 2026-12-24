package app.unichat.ui.chats;

import app.unichat.api.MenuItem.Check;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/** Menus as the core offers them (a row's, the list's own, the open chat's "⋯"), drawn and told back; and plain items. */
public final class ChatMenus {
    private ChatMenus() {}

    /** {@code items} as a menu: submenus, ticks, lines and dangerous ones as the core marks them; {@code chosen} hears each. */
    public static ContextMenu of(List<app.unichat.api.MenuItem> items, Consumer<app.unichat.api.MenuItem> chosen) {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(drawn(items, chosen));
        return menu;
    }

    private static List<MenuItem> drawn(List<app.unichat.api.MenuItem> items, Consumer<app.unichat.api.MenuItem> chosen) {
        List<MenuItem> out = new java.util.ArrayList<>();
        for (app.unichat.api.MenuItem i : items) {
            if (i.separatorBefore() && !out.isEmpty()) out.add(new SeparatorMenuItem());
            MenuItem m;
            if (!i.items().isEmpty()) {
                Menu sub = new Menu(i.label());
                sub.getItems().addAll(drawn(i.items(), chosen));
                m = sub;
            } else if (i.check() != Check.NONE) {
                CheckMenuItem tick = new CheckMenuItem(i.label());
                tick.setSelected(i.check() == Check.ON);
                m = tick;
            } else {
                m = new MenuItem(i.label());
            }
            m.setMnemonicParsing(false); // a name is text: "a_b" keeps its underscore
            m.setDisable(!i.enabled());
            m.setId(i.id());
            if (i.danger()) m.getStyleClass().add("danger");
            if (i.items().isEmpty()) m.setOnAction(e -> chosen.accept(i));
            out.add(m);
        }
        return out;
    }

    /** The menu key lands on the list, not on a row: it opens the selected row's menu ({@code menu} may give none). */
    static <T> void onMenuKey(ListView<T> list, Function<T, @Nullable ContextMenu> menu) {
        list.setOnContextMenuRequested(e -> {
            T row = list.getSelectionModel().getSelectedItem();
            ContextMenu m = row != null && e.isKeyboardTrigger() ? menu.apply(row) : null;
            if (m != null) m.show(list, e.getScreenX(), e.getScreenY());
        });
    }

    public static MenuItem item(String text, Runnable action) {
        MenuItem i = new MenuItem(text);
        i.setOnAction(e -> action.run());
        return i;
    }

    public static MenuItem danger(MenuItem i) {
        i.getStyleClass().add("danger");
        return i;
    }
}
