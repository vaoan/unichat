package app.unichat.ui.chats;

import app.unichat.service.InboxRows;
import app.unichat.service.ChatFilter;
import app.unichat.ui.Icons;
import app.unichat.ui.ListRows;
import app.unichat.ui.Nodes;
import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.application.Platform;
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

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.Objects;

/** A server's channels, which slide over the chat list like a Telegram forum's topics. */
final class SpaceChannelsView extends VBox {
    private final ChatService svc;
    private final Spaces spaces;
    private final Consumer<Chat> open;
    private final ObservableList<Chat> items = FXCollections.observableArrayList();
    private final ListView<Chat> list = new ListView<>(items);
    private final Label title = new Label();
    private final Button markRead = Icons.iconButton(Icons.CHECK_DOUBLE, I18n.t("spaceChannels.markAllRead"), this::markRead);
    private final Button back;
    private final Set<String> channelsAsked = new HashSet<>();
    /** The server showing, or null. */
    private @Nullable String openId;
    private InboxRows.Rows rows = InboxRows.Rows.EMPTY;
    private boolean updating;

    SpaceChannelsView(ChatService svc, Spaces spaces, Supplier<ListCell<Chat>> cells, Consumer<Chat> open,
                      Function<Chat, @Nullable ContextMenu> rowMenu, Runnable onBack) {
        this.svc = svc;
        this.spaces = spaces;
        this.open = open;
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

    private void configureList(Supplier<ListCell<Chat>> cells, Function<Chat, @Nullable ContextMenu> rowMenu, Runnable onBack) {
        list.getStyleClass().addAll("chat-list", "space-list");
        list.setCellFactory(v -> cells.get());
        Label noChannels = new Label(I18n.t("spaceChannels.loading"));
        noChannels.getStyleClass().add("empty-label");
        list.setPlaceholder(noChannels);
        ChatMenus.onMenuKey(list, rowMenu);
        list.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) open.accept(list.getSelectionModel().getSelectedItem());
            if (e.getCode() == KeyCode.ESCAPE || e.getCode() == KeyCode.LEFT) {
                onBack.run();
                e.consume();
            }
        });
        list.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> {
            // After the list has finished selecting (see ChatListPane).
            if (!updating && c != null && list.isFocused() && actsLikeChat(c)) Platform.runLater(() -> {
                if (list.getSelectionModel().getSelectedItem() == c) open.accept(c);
            });
        });
        setVgrow(list, Priority.ALWAYS);
    }

    @Nullable String openId() { return openId; }

    boolean isOpen() { return openId != null; }

    /** Shows server {@code id}; call {@link #refresh} next. */
    void open(String id) {
        // Discord brings a server's channels as people write in them: on opening, ask for all of them (once).
        if (channelsAsked.add(id)) svc.loadAllChannels(id).exceptionally(e -> null);
        openId = id;
        spaces.ensureNames(id);
    }

    /** Back to whatever it covers; call {@link #refresh} next. */
    void close() {
        openId = null;
    }

    boolean isUnjoined(Chat c) {
        return rows.unjoined().contains(c.id());
    }

    boolean actsLikeChat(Chat c) {
        return !c.space() && !Spaces.isOffer(c) && !isUnjoined(c);
    }

    /** Reads the open server's channels from {@code all}, for {@link #showRows} to put on screen. */
    void refresh(List<Chat> all, ChatFilter f) {
        String id = openId;
        if (id == null) {
            rows = InboxRows.Rows.EMPTY;
        } else {
            Chat s = Objects.requireNonNull(svc.chat(id), "ChatListPane.refresh closes a server that's gone first");
            title.setText(s.title());
            rows = InboxRows.channels(all, id, f.accountId(), spaces.names());
            list.setAccessibleText(I18n.t("spaceChannels.listLabel", s.title()));
        }
    }

    /** Puts the rows in the list and runs {@code select}: what a redraw selects isn't the person opening a channel. */
    void showRows(Runnable select) {
        updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
        try {
            ListRows.show(items, rows.rows(), Chat::id);
            select.run();
        } finally {
            updating = false;
        }
    }

    void redraw() {
        ListRows.redraw(list);
        markRead.setDisable(items.stream().noneMatch(c -> actsLikeChat(c) && c.isUnread()));
    }

    void setBackText(String text) {
        back.setAccessibleText(text);
        back.getTooltip().setText(text);
    }

    void select(@Nullable String chatId) {
        int si = -1;
        for (int i = 0; i < items.size(); i++) if (items.get(i).id().equals(chatId)) si = i;
        if (si >= 0) list.getSelectionModel().select(si);
        else list.getSelectionModel().clearSelection();
    }

    /** Keyboard into the list, keeping the open chat selected. */
    void focusList() {
        list.requestFocus();
        if (list.getSelectionModel().isEmpty() && !items.isEmpty()) list.getSelectionModel().select(0);
    }

    /** Keyboard into the list on opening: a first row selected only to have somewhere to start, not opened. */
    void focusOnOpening() {
        list.requestFocus();
        if (list.getSelectionModel().isEmpty() && !items.isEmpty()) {
            updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
            list.getSelectionModel().select(0);
            updating = false;
        }
    }

    /** Clears the unread state of every channel of the open server. */
    private void markRead() {
        for (Chat c : List.copyOf(items)) if (actsLikeChat(c) && c.isUnread()) svc.markRead(c.id());
        list.requestFocus();
    }
}
