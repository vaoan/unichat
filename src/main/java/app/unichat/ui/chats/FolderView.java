package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.model.Chat;
import app.unichat.service.ChatFolders;
import app.unichat.service.Folder;
import app.unichat.support.I18n;
import app.unichat.ui.FxCoalescer;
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
import javafx.scene.control.Menu;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The chat column while in folders, like Discord's servers or Telegram's folders, as the core drew it: the list of names
 * and, on clicking one, the list is replaced by its chats (not an accordion).
 */
final class FolderView extends VBox {
    /** List ids of folders' rows. */
    static final String PREFIX = "folder:";

    private final ChatFolders folders;
    private final Consumer<ChatList.Row> open;
    private final Consumer<@Nullable String> openFolder;
    private final ObservableList<ChatList.Row> names = FXCollections.observableArrayList();
    private final ListView<ChatList.Row> nameList = new ListView<>(names);
    private final ObservableList<ChatList.Row> chats = FXCollections.observableArrayList();
    private final ListView<ChatList.Row> chatList = new ListView<>(chats);
    private final Label folderTitle = new Label();
    private final Label none = new Label();
    private final Label emptyFolder = new Label();
    private final Button back;
    private final Button create;
    private final VBox namesView;
    private final VBox insideView;
    private final FolderDialogs dialogs;
    private @Nullable Runnable onLeave;
    /** The folder whose chats are showing, or null for the names. */
    private @Nullable String openId;
    private @Nullable String selectedChatId;
    private boolean updating;
    /** The open chat brought into view, later (counted, so tests wait for it). */
    private final FxCoalescer revealOpen = new FxCoalescer(() -> reveal(Math.max(0, chatList.getSelectionModel().getSelectedIndex())));

    /**
     * {@code open}: a chat or server row clicked; {@code openFolder}: the person opened a folder, or went back to the
     * names with null (told to the core, which keeps it).
     */
    FolderView(ChatFolders folders, FolderDialogs dialogs, Supplier<ListCell<ChatList.Row>> cells, Consumer<ChatList.Row> open,
               Consumer<@Nullable String> openFolder, Function<ChatList.Row, @Nullable ContextMenu> rowMenu) {
        this.folders = folders;
        this.dialogs = dialogs;
        this.open = open;
        this.openFolder = openFolder;
        getStyleClass().add("folder-view");

        create = new Button(I18n.t("folders.new"));
        create.setGraphic(Icons.icon(Icons.PLUS, 16));
        create.getStyleClass().addAll("secondary-button", "folder-new");
        create.setMaxWidth(Double.MAX_VALUE);
        create.setOnAction(e -> dialogs.create(this::focus));
        configureNames(cells, rowMenu);
        namesView = new VBox(8, create, nameList);
        namesView.getStyleClass().add("folder-names");
        // A filter: the list would take Esc for itself. Left stays with the list, inside a folder it means back.
        namesView.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            Runnable leave = onLeave;
            if (e.getCode() == KeyCode.ESCAPE && leave != null) {
                leave.run();
                e.consume();
            }
        });

        back = Icons.iconButton(Icons.CHEVRON_LEFT, I18n.t("folders.back"), this::showNames);
        folderTitle.getStyleClass().addAll("space-title", "folder-title");
        folderTitle.setMinWidth(0);
        folderTitle.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(folderTitle, Priority.ALWAYS);
        HBox header = new HBox(8, back, folderTitle);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("space-header");
        configureChats(cells, rowMenu);
        insideView = new VBox(6, header, chatList);

        for (VBox v : List.of(namesView, insideView)) setVgrow(v, Priority.ALWAYS);
        getChildren().addAll(namesView, insideView);
        showCurrent();
    }

    /** Esc on the names: out of folders. */
    void setOnLeave(Runnable onLeave) { this.onLeave = onLeave; }

    /** The folder whose chats are showing, or null for the names. */
    @Nullable String openId() { return openId; }

    ListView<ChatList.Row> chatList() { return chatList; }

    private void configureNames(Supplier<ListCell<ChatList.Row>> cells, Function<ChatList.Row, @Nullable ContextMenu> rowMenu) {
        nameList.getStyleClass().addAll("chat-list", "folder-list");
        nameList.setAccessibleText(I18n.t("folders.title"));
        nameList.setAccessibleHelp(I18n.t("folders.listHelp"));
        nameList.setCellFactory(v -> cells.get());
        none.getStyleClass().add("empty-label");
        none.setWrapText(true);
        nameList.setPlaceholder(none);
        nameList.setOnKeyPressed(e -> {
            ChatList.Row r = nameList.getSelectionModel().getSelectedItem();
            Folder f = r == null ? null : folder(r);
            if (r == null || f == null) return;
            switch (e.getCode()) {
                case ENTER, RIGHT -> open.accept(r);
                case F2 -> dialogs.rename(f, this::focus);
                case DELETE, BACK_SPACE -> dialogs.delete(f, this::focus);
                default -> { return; }
            }
            e.consume();
        });
        ChatMenus.onMenuKey(nameList, rowMenu);
        setVgrow(nameList, Priority.ALWAYS);
    }

    private void configureChats(Supplier<ListCell<ChatList.Row>> cells, Function<ChatList.Row, @Nullable ContextMenu> rowMenu) {
        chatList.getStyleClass().addAll("chat-list", "folder-chats");
        chatList.setCellFactory(v -> cells.get());
        emptyFolder.getStyleClass().add("empty-label");
        emptyFolder.setWrapText(true);
        chatList.setPlaceholder(emptyFolder);
        ChatMenus.onMenuKey(chatList, rowMenu);
        chatList.setOnKeyPressed(e -> {
            ChatList.Row sel = chatList.getSelectionModel().getSelectedItem();
            if (e.getCode() == KeyCode.ENTER || (e.getCode() == KeyCode.RIGHT && sel != null && sel.kind() == ChatList.Kind.SERVER)) {
                if (sel != null) open.accept(sel);
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE || e.getCode() == KeyCode.LEFT) {
                showNames();
                e.consume();
            }
        });
        // Arrowing onto a chat opens it; a server waits for Enter or a click, as in the inbox.
        chatList.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> {
            // After the list has finished selecting (see ChatListPane).
            if (!updating && c != null && chatList.isFocused() && c.kind() == ChatList.Kind.CHAT) Platform.runLater(() -> {
                if (chatList.getSelectionModel().getSelectedItem() == c) open.accept(c);
            });
        });
        setVgrow(chatList, Priority.ALWAYS);
    }

    /** The folder a row names, or null (one deleted meanwhile, or another kind of row). */
    @Nullable Folder folder(ChatList.Row r) {
        if (r.kind() != ChatList.Kind.FOLDER) return null;
        String id = r.id().substring(PREFIX.length());
        return folders.folders().stream().filter(f -> f.id().equals(id)).findFirst().orElse(null);
    }

    /** Back to the names: told to the core, which draws them (on the folder you came from). */
    void showNames() {
        openFolder.accept(null);
    }

    /**
     * Shows the folders as the core drew them: the names ({@code header} null) or folder {@code folderId}'s chats, under its
     * header; {@code empty} when there are none.
     */
    void draw(@Nullable String folderId, ChatList.@Nullable Header header, List<ChatList.Row> rows, String empty) {
        String was = openId;
        String inside = header == null ? null : folderId;
        openId = inside;
        boolean hadFocus = chatList.isFocused();
        updating = true;
        try {
            if (inside == null || header == null) {
                ChatList.Row selected = nameList.getSelectionModel().getSelectedItem();
                ListRows.show(names, rows, ChatList.Row::id);
                selectIn(nameList, was != null ? PREFIX + was : selected == null ? null : selected.id());
                none.setText(empty);
                // Focus on a button doesn't read the list's placeholder, so the button says it.
                create.setAccessibleHelp(rows.isEmpty() ? empty : null);
            } else {
                ChatList.Row keep = chatList.getSelectionModel().getSelectedItem();
                ListRows.show(chats, rows, ChatList.Row::id);
                selectIn(chatList, keep == null || !inside.equals(was) ? selectedChatId : keep.id());
                emptyFolder.setText(empty);
                folderTitle.setText(header.title());
                back.setAccessibleText(header.back());
                back.getTooltip().setText(header.back());
                chatList.setAccessibleText(I18n.t("folders.chatsOf", header.title()));
            }
        } finally {
            updating = false;
        }
        showCurrent();
        if (inside != null && !inside.equals(was)) {
            // After the layout: the list was hidden and empty until now, so it can't yet tell how far a row is.
            revealOpen.request();
        }
        if (was != null && inside == null && hadFocus) focus();
    }

    /** Back from a server: on its row, though a channel of it is what's open. */
    void focusOn(@Nullable String chatId) {
        updating = true;
        try {
            selectIn(chatList, chats.stream().anyMatch(c -> c.id().equals(chatId)) ? chatId : selectedChatId);
        } finally {
            updating = false;
        }
        focus();
    }

    /** The open chat changed: mark it here too. */
    void select(@Nullable String chatId) {
        selectedChatId = chatId;
        updating = true;
        try {
            selectIn(chatList, chatId);
        } finally {
            updating = false;
        }
    }

    /** Selects row {@code id} of {@code list}; a chat not in it leaves the chats unselected, the names as they were. */
    private void selectIn(ListView<ChatList.Row> list, @Nullable String id) {
        for (int i = 0; i < list.getItems().size(); i++) {
            if (list.getItems().get(i).id().equals(id)) {
                list.getSelectionModel().select(i);
                return;
            }
        }
        if (list == chatList) list.getSelectionModel().clearSelection();
    }

    void focus() {
        if (openId == null && names.isEmpty()) {
            create.requestFocus();
            return;
        }
        ListView<ChatList.Row> shown = openId == null ? nameList : chatList;
        shown.requestFocus();
        if (shown.getSelectionModel().isEmpty() && !shown.getItems().isEmpty()) {
            updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
            shown.getSelectionModel().select(0);
            updating = false;
        }
    }

    /** The chats on show, for moving through them with Alt+arrows; none while on the names. */
    List<ChatList.Row> rows() { return openId == null ? List.of() : chats; }

    void reveal(int row) { ListRows.scrollTo(chatList, row); }

    /** Inside a folder, a chat's menu can also take it out, right after the Carpetas submenu. */
    void offerRemoval(ContextMenu menu, Chat c) {
        Folder current = folders.folders().stream().filter(f -> f.id().equals(openId)).findFirst().orElse(null);
        if (current == null || !current.chatKeys().contains(c.prefKey())) return;
        int at = 0;
        for (int i = 0; i < menu.getItems().size(); i++) if (menu.getItems().get(i) instanceof Menu) at = i + 1;
        menu.getItems().add(at, ChatMenus.item(I18n.t("folders.removeFromThis"), () -> folders.setInFolder(current.id(), c, false)));
    }

    private void showCurrent() {
        boolean inside = openId != null;
        Nodes.show(namesView, !inside);
        Nodes.show(insideView, inside);
    }

    /** A folder's menu: rename, favorite, delete. */
    ContextMenu folderMenu(Folder f) {
        ContextMenu menu = new ContextMenu();
        menu.getItems().addAll(
                ChatMenus.item(I18n.t("folders.rename"), () -> dialogs.rename(f, this::focus)),
                ChatMenus.item(I18n.t(f.favorite() ? "folders.unfavorite" : "folders.favorite"), () -> folders.setFolderFavorite(f.id(), !f.favorite())),
                new SeparatorMenuItem(),
                ChatMenus.danger(ChatMenus.item(I18n.t("folders.delete"), () -> dialogs.delete(f, this::focus))));
        return menu;
    }
}
