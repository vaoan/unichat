package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.ui.Icons;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * The chat list's quick filters as the core offers them ({@link ChatList.Choice}), one segmented bar on one line: the
 * first as text, the others as icons (each named in its tooltip and for screen readers). The one the core says is on is
 * chosen; with none on (the archive) the last one stays.
 */
final class FilterBar extends HBox {
    private static final double ICON = 16;

    private final ToggleGroup group = new ToggleGroup();
    private final Consumer<String> choose;
    private final List<ToggleButton> parts = new ArrayList<>();
    private List<ChatList.Choice> shown = List.of();

    /** {@code choose}: the person chose a filter, by its id. */
    FilterBar(Consumer<String> choose) {
        this.choose = choose;
        getStyleClass().add("filter-bar");
    }

    /** Clicking the chosen part again keeps it. */
    private final javafx.beans.value.ChangeListener<javafx.scene.control.Toggle> keepOne = (o, was, now) -> {
        if (now == null && was != null) was.setSelected(true);
    };

    /** Draws {@code filters}; the parts are built again only when the core offers others. */
    void show(List<ChatList.Choice> filters) {
        if (!sameParts(filters)) build(filters);
        shown = filters;
        for (int i = 0; i < filters.size(); i++) {
            if (filters.get(i).on() && !parts.get(i).isSelected()) parts.get(i).setSelected(true);
        }
    }

    private boolean sameParts(List<ChatList.Choice> filters) {
        if (filters.size() != shown.size()) return false;
        for (int i = 0; i < filters.size(); i++) {
            ChatList.Choice a = filters.get(i);
            ChatList.Choice b = shown.get(i);
            if (!a.id().equals(b.id()) || !a.label().equals(b.label()) || !a.a11y().equals(b.a11y())) return false;
        }
        return true;
    }

    private void build(List<ChatList.Choice> filters) {
        parts.clear();
        group.getToggles().clear();
        for (int i = 0; i < filters.size(); i++) parts.add(part(filters.get(i), i == 0));
        getChildren().setAll(parts);
        // After the parts joined the group: each part's own listener makes only the chosen one a Tab stop, and one
        // that ran after this, while it chose again, set them all back to stops.
        group.selectedToggleProperty().removeListener(keepOne);
        group.selectedToggleProperty().addListener(keepOne);
    }

    /** The first part is its text; the others an icon named for the eye and the ear. */
    private ToggleButton part(ChatList.Choice c, boolean text) {
        ToggleButton b = new ToggleButton();
        b.getStyleClass().add("filter-part");
        b.setToggleGroup(group);
        b.setMinWidth(USE_PREF_SIZE); // never "Tod…"
        b.setMaxSize(Double.MAX_VALUE, Double.MAX_VALUE); // the text and the icons, one height
        setHgrow(b, Priority.ALWAYS);
        if (text) {
            b.setText(c.label());
        } else {
            b.setGraphic(Icons.icon(icon(c.id()), ICON));
            b.setTooltip(new Tooltip(c.label()));
            b.getStyleClass().add("filter-icon");
        }
        b.setAccessibleText(c.a11y());
        b.setOnAction(e -> choose.accept(c.id()));
        return b;
    }

    /** Each filter's icon, by the list it shows. */
    private static String icon(String id) {
        return switch (id) {
            case "view:UNREAD" -> Icons.UNREAD;
            case "view:FAVORITES" -> Icons.STAR;
            case "view:LOW_PRIORITY" -> Icons.LOW;
            default -> Icons.INBOX;
        };
    }
}
