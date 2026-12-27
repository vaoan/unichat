package app.unichat.ui;

import app.unichat.support.I18n;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import org.jspecify.annotations.Nullable;

/**
 * The ✕ of every search box: shown while there's text, it clears it and leaves the focus in the box. From the keyboard,
 * Esc does the same (the core's {@code CLEAR_SEARCH} in a search with text, done by {@link WindowShortcuts} through
 * {@link #clear}), so the button stays out of the Tab order.
 */
public final class SearchFields {
    private static final String CLEARABLE = "clearable";

    private SearchFields() {}

    /** {@code field} in a box of its own with its ✕. */
    public static StackPane clearable(TextField field) {
        StackPane box = new StackPane(field);
        addClear(box, field);
        return box;
    }

    /** Adds the ✕ to the box that already holds {@code field} (with its magnifying glass, say). */
    public static void addClear(StackPane box, TextField field) {
        Button clear = Icons.iconButton(Icons.CLOSE, I18n.t("search.clear"), () -> {
            field.clear();
            field.requestFocus();
        });
        clear.getStyleClass().add("search-clear");
        clear.setFocusTraversable(false);
        clear.visibleProperty().bind(field.textProperty().isNotEmpty());
        StackPane.setAlignment(clear, Pos.CENTER_RIGHT);
        StackPane.setMargin(clear, new Insets(0, 4, 0, 0));
        box.getChildren().add(clear);
        field.getStyleClass().add(CLEARABLE);
    }

    /** Whether {@code focused} is a search box (one with its ✕). */
    static boolean isSearch(@Nullable Node focused) {
        return focused instanceof TextField f && f.getStyleClass().contains(CLEARABLE);
    }

    /** Where the keyboard is in the search box {@code field}, for the core's keys: a search, with text in it or not. */
    public static app.unichat.api.KeyState state(TextField field, app.unichat.api.KeyState.Flag... more) {
        java.util.Set<app.unichat.api.KeyState.Flag> flags = java.util.EnumSet.noneOf(app.unichat.api.KeyState.Flag.class);
        flags.addAll(java.util.List.of(more));
        if (!field.getText().isEmpty()) flags.add(app.unichat.api.KeyState.Flag.HAS_TEXT);
        return new app.unichat.api.KeyState(app.unichat.api.KeyState.Zone.SEARCH, flags);
    }

    /** Empties {@code focused} when it's a search box; the focus stays there. */
    static void clear(@Nullable Node focused) {
        if (isSearch(focused) && focused instanceof TextField f) f.clear();
    }
}
