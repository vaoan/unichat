package app.unichat.ui.emoji;

import org.jspecify.annotations.Nullable;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.ListRows;
import app.unichat.ui.SearchFields;
import app.unichat.ui.Shortcuts;
import app.unichat.api.Picks;
import app.unichat.model.MediaLibrary;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Every emoji, by group, in a virtual list: only the rows on screen exist and are reused while scrolling (1870
 * buttons at once scrolled at ~9 frames a second), with a search box on top (names in the language in use,
 * the core's). The side panel's tab ({@link Picks.EmojiMode#PANEL}) starts with your favourites and the ones used last;
 * favourites change at once (right-click → add), recents when the tab is shown again, so nothing moves under the
 * pointer. The reaction picker ({@link Picks.EmojiMode#REACTIONS}) starts with the ones you react with most. Arrow keys move between
 * emoji, scrolling as needed, since those off screen have no button to Tab to; ↓ goes from the search to them.
 */
public final class EmojiGrid extends javafx.scene.layout.VBox {
    private static final double GAP = 2;

    /** The Emojis tab: what goes on screen, and what to run each time it's shown. */
    public record Tab(javafx.scene.Parent node, Runnable refresh) {}

    private final Picks library;
    private final Picks.EmojiMode mode;
    private final javafx.scene.control.TextField search = new javafx.scene.control.TextField();
    private final Consumer<String> onPick;
    private final Consumer<String> toast;
    private final ListView<EmojiRows.Row> list = new ListView<>();
    /** One emoji button, never shown: its width, with the text size and styles of the moment, sets the columns. */
    private final Button probe = new Button("😀");
    private Map<String, Image> pictures = Map.of();
    /** What a screen reader says of each emoji drawn, as the core said it. */
    private Map<String, String> said = Map.of();
    /** The tab was shown since it was last drawn: its recents catch up. */
    private boolean catchUp;
    private int columns;

    /** {@code library}: the window's picks, whose emoji, names and recents it draws. */
    EmojiGrid(Picks library, Picks.EmojiMode mode, Consumer<String> onPick, Consumer<String> toast) {
        super(6);
        this.library = library;
        this.mode = mode;
        this.onPick = onPick;
        this.toast = toast;
        search.setPromptText(I18n.t("emoji.search"));
        search.setAccessibleText(I18n.t("emoji.search"));
        search.getStyleClass().add("emoji-search");
        search.textProperty().addListener(o -> show());
        search.setOnKeyPressed(e -> {
            KeyAction a = Shortcuts.action(e, SearchFields.state(search, KeyState.Flag.LISTS_ALL));
            if (a == KeyAction.TO_LIST || a == KeyAction.CHOOSE) {
                int first = EmojiRows.nextEmojiRow(list.getItems(), -1, 1);
                if (first < 0) return;
                if (a == KeyAction.CHOOSE) use(((EmojiRows.Emojis) list.getItems().get(first)).emoji().get(0)); // the first found
                else focusFirst(first);
                e.consume();
            }
        });
        StackPane searchBox = SearchFields.clearable(search);
        searchBox.getStyleClass().add("emoji-search-box");
        getStyleClass().add("emoji-picker");
        list.getStyleClass().add("emoji-list");
        list.setSelectionModel(null);
        list.setFocusTraversable(false);
        list.setCellFactory(v -> new Row());
        probe.getStyleClass().add("emoji-button");
        probe.setManaged(false);
        probe.setVisible(false);
        // Inside a box styled as the list, so it gets the very size of the list's buttons.
        StackPane probeBox = new StackPane(probe);
        probeBox.getStyleClass().add("emoji-list");
        probeBox.setManaged(false);
        probeBox.setVisible(false);
        StackPane body = new StackPane(probeBox, list);
        setVgrow(body, javafx.scene.layout.Priority.ALWAYS);
        getChildren().addAll(searchBox, body);
        list.widthProperty().addListener(o -> fit());
        probe.widthProperty().addListener(o -> fit());
        if (mode == Picks.EmojiMode.PANEL) PickNews.listen(library, this::show); // a popup lives a moment: it asks as it opens
        var _ = EmojiArt.pictures().thenAccept(p -> Platform.runLater(() -> {
            pictures = p;
            show();
        }));
        refresh();
    }

    public static Tab panel(Picks library, Consumer<String> onPick, Consumer<String> toast) {
        EmojiGrid grid = new EmojiGrid(library, Picks.EmojiMode.PANEL, onPick, toast);
        return new Tab(grid, grid::refresh);
    }

    /** Where typing goes first in a picker that opens to choose one. */
    javafx.scene.control.TextField searchField() { return search; }

    /** When the tab is shown: recents catch up (the core's), at the next drawing. */
    void refresh() {
        catchUp = true;
        show();
    }

    @Override
    protected void layoutChildren() { // the probe isn't laid out by its box (unmanaged): sized here
        super.layoutChildren();
        probe.autosize();
    }

    private void fit() {
        double cell = probe.getWidth() + GAP;
        if (cell <= GAP || list.getWidth() <= 0) return;
        // The cells' own padding and room for the scroll bar.
        int fits = (int) Math.max(1, Math.floor((list.getWidth() - 2 * 10 - 16) / cell));
        if (fits == columns) return;
        columns = fits;
        show();
    }

    /** Draws the core's sections, once it has a width. */
    private void show() {
        if (columns == 0) return;
        boolean shown = catchUp;
        catchUp = false;
        ListRows.show(list.getItems(), EmojiRows.rows(sections(shown), columns), EmojiGrid::id);
    }

    private List<EmojiRows.Section> sections(boolean caughtUp) {
        List<EmojiRows.Section> out = new ArrayList<>();
        Map<String, String> names = new HashMap<>();
        for (Picks.EmojiSection s : library.emojiSections(mode, search.getText(), caughtUp)) {
            for (Picks.Emoji e : s.emoji()) names.put(e.glyph(), e.a11y());
            out.add(new EmojiRows.Section(s.id(), s.title(), shown(s.emoji().stream().map(Picks.Emoji::glyph).toList()), s.hint()));
        }
        said = names;
        return out;
    }

    /** Those JavaFX draws in pieces come in once drawn as pictures; the ones that can't be stay out. */
    private List<String> shown(List<String> emoji) {
        return emoji.stream().filter(e -> !EmojiArt.inPieces(e) || pictures.containsKey(e)).toList();
    }

    private static Object id(EmojiRows.Row r) {
        return switch (r) {
            case EmojiRows.Title t -> "title:" + t.text();
            case EmojiRows.Hint h -> "hint:" + h.text();
            case EmojiRows.Emojis e -> e.key() + e.emoji();
        };
    }

    private void use(String e) {
        onPick.accept(e);
        if (mode == Picks.EmojiMode.PANEL) library.used(MediaLibrary.emoji(e));
    }

    /**
     * ← → along the emoji, ↑ ↓ between rows ({@code a}, from the emoji at {@code row}, {@code col}): to the emoji there,
     * scrolling it into view first if needed. False when {@code a} isn't a move; at an edge it moves nowhere, taken.
     */
    private boolean move(int row, int col, KeyAction a) {
        List<EmojiRows.Row> rows = list.getItems();
        int r = row;
        int c = col;
        switch (a) {
            case MOVE_LEFT -> {
                if (--c < 0) {
                    r = EmojiRows.nextEmojiRow(rows, row, -1);
                    c = Integer.MAX_VALUE;
                }
            }
            case MOVE_RIGHT -> {
                if (++c >= ((EmojiRows.Emojis) rows.get(row)).emoji().size()) {
                    r = EmojiRows.nextEmojiRow(rows, row, 1);
                    c = 0;
                }
            }
            case MOVE_UP -> r = EmojiRows.nextEmojiRow(rows, row, -1);
            case MOVE_DOWN -> r = EmojiRows.nextEmojiRow(rows, row, 1);
            default -> {
                return false;
            }
        }
        if (r < 0) return true;
        int target = r;
        int at = Math.min(c, ((EmojiRows.Emojis) rows.get(r)).emoji().size() - 1);
        if (!focus(target, at)) {
            list.scrollTo(target);
            Platform.runLater(() -> focus(target, at));
        }
        return true;
    }

    private void focusFirst(int row) {
        if (!focus(row, 0)) {
            list.scrollTo(row);
            Platform.runLater(() -> focus(row, 0));
        }
    }

    private boolean focus(int row, int col) {
        for (Node n : list.lookupAll(".emoji-row")) {
            if (n instanceof Row cell && cell.getIndex() == row && col < cell.buttons.size() && cell.buttons.get(col).isVisible()) {
                cell.buttons.get(col).requestFocus();
                return true;
            }
        }
        return false;
    }

    /** One row: a title, a hint, or emoji buttons kept from one item to the next. */
    private final class Row extends ListCell<EmojiRows.Row> {
        private final HBox box = new HBox(GAP);
        private final List<Button> buttons = new ArrayList<>();
        private final Label label = new Label();

        Row() {
            getStyleClass().add("emoji-row");
            label.setWrapText(true);
            // A row's graphic isn't told the list's width: without a bound, a long hint ran past the edge.
            label.maxWidthProperty().bind(list.widthProperty().subtract(2 * 10 + 16));
            label.setMinHeight(USE_PREF_SIZE);
        }

        @Override
        protected void updateItem(EmojiRows.Row item, boolean empty) {
            super.updateItem(item, empty);
            app.unichat.support.Drawing.run(() -> drawItem(item));
        }

        private void drawItem(EmojiRows.@Nullable Row item) {
            setText(null);
            switch (item) {
                case null -> setGraphic(null);
                case EmojiRows.Title t -> label(t.text(), "emoji-category");
                case EmojiRows.Hint h -> label(h.text(), "settings-help");
                case EmojiRows.Emojis e -> {
                    while (buttons.size() < e.emoji().size()) buttons.add(button(buttons.size()));
                    for (int i = 0; i < e.emoji().size(); i++) draw(buttons.get(i), e.emoji().get(i));
                    box.getChildren().setAll(buttons.subList(0, e.emoji().size()));
                    setGraphic(box);
                }
            }
        }

        private void label(String text, String style) {
            label.setText(text);
            label.getStyleClass().setAll("label", style);
            setGraphic(label);
        }

        private Button button(int col) {
            Button b = new Button();
            b.getStyleClass().add("emoji-button");
            ImageView view = new ImageView();
            view.setPreserveRatio(true);
            view.setSmooth(true);
            view.fitHeightProperty().bind(b.fontProperty().map(f -> f.getSize() * EmojiArt.FIT));
            b.setUserData(view);
            b.setOnAction(ev -> {
                if (b.getProperties().get("emoji") instanceof String e) use(e); // put there when drawn
            });
            // The core's keys to choose (Enter, Space): a button alone fires on Space only. A filter, before the button
            // arms on Space; a key held down repeats its press, and picks once, at the first, until it's let go.
            boolean[] held = {false};
            b.addEventFilter(KeyEvent.KEY_PRESSED, ev -> {
                if (Shortcuts.action(ev, KeyState.of(KeyState.Zone.CHOICE)) != KeyAction.CHOOSE) return;
                ev.consume();
                if (!held[0]) b.fire();
                held[0] = true;
            });
            b.addEventFilter(KeyEvent.KEY_RELEASED, ev -> {
                if (Shortcuts.action(ev, KeyState.of(KeyState.Zone.CHOICE)) == KeyAction.CHOOSE) held[0] = false;
            });
            b.focusedProperty().addListener((o, was, is) -> held[0] = false); // let go elsewhere (the panel closed on the pick)
            b.setOnKeyPressed(ev -> {
                KeyAction a = Shortcuts.action(ev, KeyState.of(KeyState.Zone.CHOICE));
                if (move(getIndex(), col, a)) ev.consume();
            });
            return b;
        }

        private void draw(Button b, String e) {
            b.getProperties().put("emoji", e);
            Image picture = pictures.get(e);
            ImageView view = (ImageView) b.getUserData();
            view.setImage(picture);
            b.setGraphic(picture == null ? null : view);
            b.setText(picture == null ? e : null);
            b.setAccessibleText(said.getOrDefault(e, e));
            if (mode == Picks.EmojiMode.PANEL) LibraryMenu.attach(b, library, MediaLibrary.emoji(e), () -> null, () -> use(e), toast);
        }
    }
}
