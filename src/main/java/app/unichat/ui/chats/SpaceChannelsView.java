package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.MenuItem;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.ListRows;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/** A server's channels as the core drew them, which slide over the chat list like a Telegram forum's topics. */
final class SpaceChannelsView extends VBox {
    private final RowMenus menus;
    private final Consumer<ChatList.Row> open;
    /** A chat row arrowed onto: opened, the keyboard staying here. */
    private final Consumer<ChatList.Row> arrowed;
    private final ObservableList<ChatList.Row> items = FXCollections.observableArrayList();
    private final ListView<ChatList.Row> list = new ListView<>(items);
    private final Label title = new Label();
    private final Label empty = new Label();
    /** The header's action (its channels all read), as the core offers it. */
    private final Button markRead = Icons.iconButton(Icons.CHECK_DOUBLE, I18n.t("spaceChannels.markAllRead"), null);
    private final Button back;
    /** The server showing, or null. */
    private @Nullable String openId;
    private boolean updating;

    SpaceChannelsView(RowMenus menus, Supplier<ListCell<ChatList.Row>> cells, Consumer<ChatList.Row> open, Consumer<ChatList.Row> arrowed,
                      Function<ChatList.Row, @Nullable ContextMenu> rowMenu, Runnable onBack) {
        this.menus = menus;
        this.open = open;
        this.arrowed = arrowed;
        back = Icons.iconButton(Icons.CHEVRON_LEFT, I18n.t("spaceChannels.back"), onBack);
        title.getStyleClass().add("space-title");
        title.setMinWidth(0);
        title.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(title, Priority.ALWAYS);
        HBox header = new HBox(8, back, title, markRead);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("space-header");
        configureList(cells, rowMenu, onBack);
        setSpacing(6);
        getChildren().addAll(header, list);
        getStyleClass().add("space-view");
        setVgrow(this, Priority.ALWAYS);
        Nodes.show(this, false);
    }

    private void configureList(Supplier<ListCell<ChatList.Row>> cells, Function<ChatList.Row, @Nullable ContextMenu> rowMenu, Runnable onBack) {
        list.getStyleClass().addAll("chat-list", "space-list");
        list.setCellFactory(v -> cells.get());
        empty.getStyleClass().add("empty-label");
        empty.setWrapText(true);
        list.setPlaceholder(empty);
        ChatMenus.onMenuKey(list, rowMenu);
        list.setOnKeyPressed(e -> {
            ChatList.Row sel = list.getSelectionModel().getSelectedItem();
            if (e.getCode() == KeyCode.ENTER && sel != null) open.accept(sel);
            if (e.getCode() == KeyCode.ESCAPE || e.getCode() == KeyCode.LEFT) {
                onBack.run();
                e.consume();
            }
        });
        KeyedSelection keyed = KeyedSelection.of(list);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> {
            // After the list has finished selecting (see ChatListPane).
            if (!updating && c != null && list.isFocused() && c.kind() == ChatList.Kind.CHAT) Platform.runLater(() -> {
                if (list.getSelectionModel().getSelectedItem() == c && keyed.byKeys()) arrowed.accept(c); // a press opens its row itself
            });
        });
        setVgrow(list, Priority.ALWAYS);
    }

    @Nullable String openId() { return openId; }

    boolean isOpen() { return openId != null; }

    /**
     * Shows server {@code id} (null: none) as the core drew it, its header and rows, and runs {@code select}: what a
     * redraw selects isn't the person opening a channel.
     */
    void draw(@Nullable String id, ChatList.@Nullable Header header, List<ChatList.Row> rows, String emptyText, Runnable select) {
        openId = header == null ? null : id;
        if (header != null) {
            title.setText(header.title());
            back.setAccessibleText(header.back());
            back.getTooltip().setText(header.back());
            list.setAccessibleText(I18n.t("spaceChannels.listLabel", header.title()));
        }
        empty.setText(emptyText);
        updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
        try {
            ListRows.show(items, openId == null ? List.of() : rows, ChatList.Row::id);
            select.run();
        } finally {
            updating = false;
        }
        drawAction(header == null ? List.of() : header.actions());
        Nodes.show(this, openId != null);
    }

    /** The rows on show. */
    List<ChatList.Row> rows() { return items; }

    /**
     * Selects row {@code rowId} (the open chat), or none when it isn't here; a row the person is on while the list has the
     * keyboard (a first one to start from, one arrowed onto) stays, whatever the core redraws meanwhile.
     */
    void select(@Nullable String rowId) {
        int si = -1;
        for (int i = 0; i < items.size(); i++) if (items.get(i).id().equals(rowId)) si = i;
        if (si < 0 && KeyedSelection.held(list)) return;
        updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
        try {
            if (si >= 0) list.getSelectionModel().select(si);
            else list.getSelectionModel().clearSelection();
        } finally {
            updating = false;
        }
    }

    void scrollTo(int row) { list.scrollTo(row); }

    /**
     * Keyboard into the list (on opening, or by F6), keeping the open chat selected; with none, a first row selected only
     * to have somewhere to start, not opened.
     */
    void focusList() {
        list.requestFocus();
        if (list.getSelectionModel().isEmpty() && !items.isEmpty()) {
            updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
            list.getSelectionModel().select(0);
            updating = false;
        }
    }

    /** The header's action from the core (the server's channels all read): its words, whether it's offered, told back. */
    private void drawAction(List<MenuItem> actions) {
        Nodes.show(markRead, !actions.isEmpty());
        if (actions.isEmpty()) return;
        MenuItem action = actions.getFirst();
        markRead.setAccessibleText(action.label());
        markRead.getTooltip().setText(action.label());
        markRead.setDisable(!action.enabled());
        markRead.setOnAction(e -> {
            menus.choose(ChatList.HEADER, action, list::requestFocus);
            list.requestFocus();
        });
    }
}
