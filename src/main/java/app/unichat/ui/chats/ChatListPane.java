package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Account;
import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.ChatFilter;
import app.unichat.service.ChatService;
import app.unichat.service.Folder;
import app.unichat.support.I18n;
import app.unichat.ui.Chips;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Icons;
import app.unichat.ui.KeptPlace;
import app.unichat.ui.ListRows;
import app.unichat.ui.Nodes;
import app.unichat.ui.SearchFields;
import app.unichat.ui.Shortcuts;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

/**
 * Left column: the chat list as the core draws it ({@link ChatList}): title, search, quick filters ({@link FilterBar}),
 * accounts, favorites ({@link FavoritesRow}) and the rows, or a server's channels or the folders over them. What the
 * person does is told to the core, which moves the window's place; the pane draws it again once the core has it.
 */
public final class ChatListPane extends VBox {
    private final ChatService svc;
    private final ChatList chatList;
    /** Where the window is, told to the core: every move goes through it. */
    private final KeptPlace kept;
    /** The core's place as last drawn. */
    private final ReadOnlyObjectWrapper<Place> place = new ReadOnlyObjectWrapper<>(Place.START);
    private final ObservableList<ChatList.Row> items = FXCollections.observableArrayList();
    private final ListView<ChatList.Row> list = new ListView<>(items);
    private final FavoritesRow favorites = new FavoritesRow(() -> choose("view:" + View.FAVORITES.name()));
    private final FavoriteTiles tiles;
    private final FlowPane accountRow = new FlowPane(6, 6);
    private final Label title = new Label();
    private final Label empty = new Label();
    /** "Recuperar desde la nube", under the empty list when the core offers it. */
    private final javafx.scene.control.Button recover = new javafx.scene.control.Button();
    private final TextField search = new TextField();
    /** Searches told and not yet taken by the core: what's typed wins over an older place drawn meanwhile. */
    private final AtomicInteger searching = new AtomicInteger();
    private boolean echoing;
    private final Spaces spaces;
    private final FilterBar filterBar;
    private final Consumer<Chat> onOpen;
    private @Nullable String selectedId;
    private boolean updating;
    /** The server row the keyboard is on, if any (it opens on Enter, not on arrowing). */
    private @Nullable String arrowedRow;
    /** A server's channels, covering the list while open. */
    private final SpaceChannelsView channels;
    private final javafx.scene.control.Button newChat = Icons.iconButton(Icons.PLUS, I18n.t("chatList.newChat"), () -> choose("newChat"));
    private final FolderDialogs folderDialogs;
    private final FolderView folderView;
    /** The drawing asked for: once per change, whatever asked (the core, a move told, the window's own redraw). */
    private final FxCoalescer redraw = new FxCoalescer(this::refresh);
    /** What to do once the next drawing is on screen (focus where the person went). */
    private @Nullable Runnable afterDrawn;
    private Runnable onDrawn = () -> { };
    /** A drawing was asked for while the window was hidden. */
    private boolean staleWhileHidden;

    /**
     * {@code kept}: where the core keeps this window, told each move; {@code chatList}: the window's list in the core,
     * drawn as it says.
     */
    public ChatListPane(ChatService svc, KeptPlace kept, ChatList chatList, Consumer<Chat> onOpen, FolderDialogs folderDialogs) {
        this.svc = svc;
        this.kept = kept;
        this.chatList = chatList;
        this.onOpen = onOpen;
        this.folderDialogs = folderDialogs;
        this.spaces = new Spaces(svc, onOpen);
        this.tiles = new FavoriteTiles(svc, t -> open(t.rowId(), t.kind(), t.whole()), this::chatMenu);
        spaces.setOnChanged(this::refresh);
        getStyleClass().add("chat-list-pane");

        Node header = buildHeader();
        Node searchBox = buildSearchBox();
        filterBar = new FilterBar(this::choose);
        configureList();
        accountRow.getStyleClass().addAll("chip-row", "account-row");
        accountRow.setAccessibleText(I18n.t("chatList.accounts"));
        channels = new SpaceChannelsView(svc, this::newCell, this::openRow, this::rowMenu, this::closeSpace);
        folderView = new FolderView(svc, folderDialogs, this::newCell, this::openRow,
                id -> kept.move(s -> s.openFolder(id)), this::rowMenu);
        folderView.setOnLeave(() -> {
            afterDrawn = list::requestFocus;
            kept.move(s -> s.show(View.INBOX));
        });
        setVgrow(folderView, Priority.ALWAYS);
        getChildren().addAll(header, searchBox, filterBar, accountRow, favorites, list, channels, folderView);
        kept.onMoved(redraw::request);
        chatList.onChanged(redraw::request);
        refresh();
    }

    /** The window shows again: what changed meanwhile is drawn. */
    public void catchUp() {
        if (staleWhileHidden) refresh();
    }

    /** Told after each drawing, with the core's place it drew (the rail, the sheets follow it). */
    public void setOnDrawn(Runnable r) { onDrawn = r; }

    /** The core's place as last drawn: where the list is. */
    public ReadOnlyObjectProperty<Place> placeProperty() { return place.getReadOnlyProperty(); }

    /** The chats the list shows now, as a filter of them (the core's: {@link ChatFilter#of}). */
    public ChatFilter filter() { return ChatFilter.of(place.get()); }

    /** Goes under the list, whether the inbox or a server's channels are showing. */
    public void setFooter(Node footer) {
        getChildren().add(footer);
    }

    private Node buildHeader() {
        title.getStyleClass().add("pane-title");
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        newChat.setTooltip(new javafx.scene.control.Tooltip(I18n.t("chatList.newChatTip", Shortcuts.key("N"))));
        HBox header = new HBox(6, title, headerSpacer, newChat);
        header.getStyleClass().add("chat-list-header");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private Node buildSearchBox() {
        search.setPromptText(I18n.t("chatList.searchPrompt", Shortcuts.key("K")));
        search.getStyleClass().add("search-field");
        search.setAccessibleText(I18n.t("chatList.searchLabel"));
        search.setAccessibleHelp(I18n.t("chatList.searchHelp"));
        search.textProperty().addListener((o, a, q) -> {
            if (echoing) return;
            searching.incrementAndGet();
            kept.move(s -> {
                try {
                    s.search(q);
                } finally {
                    searching.decrementAndGet();
                }
            });
        });
        search.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) search.clear();
            if (e.getCode() == KeyCode.DOWN) {
                list.requestFocus();
                list.getSelectionModel().selectFirst();
            }
            if (e.getCode() == KeyCode.ENTER && !items.isEmpty()) openRow(items.get(0));
        });
        Node searchIcon = Icons.icon(Icons.SEARCH, 14);
        StackPane searchBox = new StackPane(search, searchIcon);
        StackPane.setAlignment(searchIcon, Pos.CENTER_LEFT);
        StackPane.setMargin(searchIcon, new Insets(0, 0, 0, 10));
        searchIcon.setMouseTransparent(true);
        searchBox.getStyleClass().add("search-box");
        SearchFields.addClear(searchBox, search);
        return searchBox;
    }

    private ListCell<ChatList.Row> newCell() {
        return new ChatRowCell(svc, this::openRow, this::rowMenu, this);
    }

    private void configureList() {
        list.getStyleClass().add("chat-list");
        list.setAccessibleText(I18n.t("chatList.chats"));
        list.setCellFactory(v -> newCell());
        list.setOnKeyPressed(e -> {
            ChatList.Row sel = list.getSelectionModel().getSelectedItem();
            if (sel != null && (e.getCode() == KeyCode.ENTER || (e.getCode() == KeyCode.RIGHT && sel.kind() == ChatList.Kind.SERVER))) {
                openRow(sel);
                e.consume();
            }
        });
        // Arrowing onto a chat opens it; a server or a channel to join waits for Enter or a click.
        list.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> {
            if (updating) return;
            arrowedRow = c != null && c.kind() != ChatList.Kind.CHAT ? c.id() : null;
            // After the list has finished selecting: opening redraws and reselects it, and doing that while the
            // list is still telling its own listeners about the click made JavaFX fail (IndexOutOfBoundsException).
            if (c != null && list.isFocused() && c.kind() == ChatList.Kind.CHAT) Platform.runLater(() -> {
                if (list.getSelectionModel().getSelectedItem() == c) openRow(c);
            });
        });
        empty.getStyleClass().add("empty-label");
        empty.setWrapText(true);
        empty.setMinHeight(USE_PREF_SIZE);
        recover.getStyleClass().add("secondary-button");
        recover.setText(I18n.t("recover.button"));
        recover.setAccessibleText(I18n.t("recover.button"));
        // The column is narrow: at 160 % (and in Linux's wider fonts) the button wraps inside it, as tall as its lines,
        // never cut.
        recover.setWrapText(true);
        recover.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
        recover.setMinHeight(USE_PREF_SIZE);
        recover.setOnAction(e -> choose("recover"));
        Nodes.enterFires(recover);
        Nodes.show(recover, false);
        VBox placeholder = new VBox(4, empty, recover);
        placeholder.setAlignment(Pos.TOP_CENTER);
        placeholder.setFillWidth(false);
        placeholder.setPadding(new Insets(0, 12, 0, 12));
        recover.maxWidthProperty().bind(placeholder.widthProperty().subtract(24));
        // Where the two don't fit (a low window at 160 %) they scroll, never cut. Tab brings the button into sight.
        ScrollPane scroll = new ScrollPane(placeholder);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        list.setPlaceholder(scroll);
        ChatMenus.onMenuKey(list, this::rowMenu);
        setVgrow(list, Priority.ALWAYS);
    }

    /** The person chose {@code id} (a filter, an account, new chat, recover): told to the core. */
    private void choose(String id) {
        kept.ask(() -> chatList.choose(id));
    }

    /** Shows network {@code n} (null for all) and its account {@code accountId} (null for all of it), as the rail's buttons do. */
    public void showNetwork(@Nullable Network n, @Nullable String accountId) {
        kept.move(s -> s.showNetwork(n, accountId));
    }

    /** Shows list {@code v} with every network, unsearched: the rail's archive, the commands. */
    public void showAll(View v) {
        kept.move(s -> {
            s.showNetwork(null, null);
            s.show(v);
            s.search("");
        });
    }

    /** Shows list {@code v} over the network shown (the archive a chat opened from a search is in). */
    public void show(View v) {
        kept.move(s -> s.show(v));
    }

    public void setToast(Consumer<String> toast) { spaces.setToast(toast); }

    public void focusSearch() {
        search.requestFocus();
        search.selectAll();
    }

    /** Focuses the chat list (F6 cycle), keeping the open chat selected. */
    public void focusList() {
        if (!channels.isOpen() && foldersOpen()) {
            folderView.focus();
            return;
        }
        if (channels.isOpen()) {
            channels.focusList();
            return;
        }
        list.requestFocus();
        if (list.getSelectionModel().isEmpty() && !items.isEmpty()) list.getSelectionModel().select(0);
    }

    public void setSelected(@Nullable String chatId) {
        selectedId = chatId;
        selectInList();
        folderView.select(chatId);
    }

    /**
     * Draws the list as the core says it now; call on the FX thread (after chatsChanged, or any move). In a hidden window
     * nothing is drawn, so nothing built is ever let go (`ui/CLAUDE.md`): it waits for {@link #catchUp}.
     */
    public void refresh() {
        javafx.stage.Window shownIn = Nodes.window(this);
        if (shownIn != null && !shownIn.isShowing()) {
            staleWhileHidden = true;
            return;
        }
        staleWhileHidden = false;
        // Read before the place: a search typed after it (here, on this thread) can't be in it, and one whose move ends
        // while the place is read would otherwise be written back over by the older text.
        boolean typing = searching.get() > 0;
        Place p = kept.place();
        ChatList.ChatListView v = chatList.view();
        place.set(p);
        spaces.checkPending();
        if (!typing && !search.getText().equals(p.search())) {
            echoing = true; // NOPMD: UnusedAssignment, read by the listener the change below fires
            try {
                search.setText(p.search());
            } finally {
                echoing = false;
            }
        }
        boolean folders = p.view() == View.FOLDERS;
        String server = v.header() != null && p.spaceId() != null ? p.spaceId() : null;
        updating = true;
        try {
            ListRows.show(items, server == null && !folders ? v.rows() : List.of(), ChatList.Row::id);
            channels.draw(server, server == null ? null : v.header(), v.rows(), v.empty(), this::selectInList);
        } finally {
            updating = false;
        }
        if (folders && server == null) folderView.draw(p.folderId(), v.header(), v.rows(), v.empty());
        else if (!folders) folderView.draw(null, null, List.of(), "");
        title.setText(v.title());
        newChat.setVisible(v.offersNewChat());
        empty.setText(v.empty());
        Nodes.show(recover, v.offersRecover());
        filterBar.show(v.filters());
        Nodes.show(filterBar, !v.filters().isEmpty());
        drawAccounts(v.accounts());
        tiles.draw(favorites, v.favorites());
        Nodes.show(list, server == null && !folders);
        Nodes.show(folderView, folders && server == null);
        Runnable after = afterDrawn;
        afterDrawn = null;
        if (after != null) after.run();
        onDrawn.run();
    }

    /** "Todas · Personal · Trabajo" chips, as the core offers them. */
    private void drawAccounts(List<ChatList.Choice> accounts) {
        Nodes.show(accountRow, !accounts.isEmpty());
        accountRow.getChildren().clear();
        ToggleGroup group = new ToggleGroup();
        for (ChatList.Choice c : accounts) {
            ToggleButton b = Chips.sticky(c.label(), group, c.on(), () -> choose(c.id()));
            b.getStyleClass().add("account-chip");
            b.setAccessibleText(c.a11y());
            accountRow.getChildren().add(b);
        }
    }

    /** The networks "Load older chats" (⌘K) asks: the rail's, else every bridged one with an account. */
    public List<Network> olderChatsNetworks() {
        Network n = place.get().network();
        return n != null ? List.of(n) : svc.accounts().stream().map(Account::network).filter(Network::isBridged).distinct().toList();
    }

    private void selectInList() {
        // A server or a channel to join being arrowed through stays selected across redraws (it isn't "open").
        String keep = arrowedRow;
        if (keep != null && list.isFocused()) {
            for (int i = 0; i < items.size(); i++) {
                if (items.get(i).id().equals(keep)) {
                    list.getSelectionModel().select(i);
                    return;
                }
            }
        }
        channels.select(selectedId);
        if (selectedId == null) {
            list.getSelectionModel().clearSelection();
            return;
        }
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(selectedId)) {
                list.getSelectionModel().select(i);
                return;
            }
        }
        list.getSelectionModel().clearSelection();
    }

    /** Shows a server's channels over the list, the keyboard on them once drawn. */
    private void openSpace(String id) {
        arrowedRow = id;
        channels.opening(id);
        afterDrawn = channels::focusOnOpening;
        kept.move(s -> s.openSpace(id));
    }

    /** Back to the list, on the server you came from. */
    private void closeSpace() {
        String was = channels.openId();
        afterDrawn = () -> backOn(was);
        kept.move(s -> s.openSpace(null));
    }

    private void backOn(@Nullable String was) {
        if (foldersOpen()) {
            folderView.focusOn(was);
            return;
        }
        list.requestFocus();
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i).id().equals(was)) {
                arrowedRow = was;
                updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires
                list.getSelectionModel().select(i);
                list.scrollTo(i);
                updating = false;
                break;
            }
        }
    }

    public void showSpace(String id) {
        if (svc.chat(id) != null) openSpace(id);
    }

    /** Whether a server's channels are covering the list (Esc goes back). */
    public boolean spaceOpen() {
        return channels.isOpen();
    }

    /** Shows the list of folders (the core's: over an unfiltered inbox, unsearched), the keyboard on it once drawn. */
    public void showFolders() {
        afterDrawn = folderView::focus;
        kept.move(s -> s.show(View.FOLDERS));
    }

    /** Goes into the folder called {@code name} (snapshot diagnostics). */
    public void showFolder(String name) {
        svc.folders().stream().filter(f -> f.name().equals(name)).findFirst().ifPresent(f -> {
            afterDrawn = folderView::focus;
            kept.move(s -> s.openFolder(f.id()));
        });
    }

    public boolean foldersOpen() { return place.get().view() == View.FOLDERS; }

    ContextMenu menuFor(Chat c) {
        ContextMenu menu = c.space() ? ChatMenus.forSpace(c, svc, folderDialogs) : ChatMenus.forChat(c, svc, folderDialogs, null);
        if (!channels.isOpen() && foldersOpen()) folderView.offerRemoval(menu, c);
        return menu;
    }

    /** The menu of a row, if it has one: a channel to join or a server to add aren't chats yet. */
    @Nullable ContextMenu rowMenu(ChatList.Row r) {
        if (r.kind() == ChatList.Kind.FOLDER) {
            Folder f = folderView.folder(r);
            return f == null ? null : folderView.folderMenu(f);
        }
        return r.kind() == ChatList.Kind.CHAT || r.kind() == ChatList.Kind.SERVER ? chatMenu(r.id()) : null;
    }

    /** A chat's or server's menu, by its id; none for one gone meanwhile. */
    private @Nullable ContextMenu chatMenu(String id) {
        Chat c = svc.chat(id);
        return c == null ? null : menuFor(c);
    }

    private Consumer<Chat> onSpaceOpened = c -> { };

    /** Told each server or group opened in the list (its channels shown). */
    public void setOnSpaceOpened(Consumer<Chat> l) { onSpaceOpened = l; }

    /** Row {@code r} clicked or chosen: a chat opens, a server shows its channels, a folder its chats; the others join or add. */
    void openRow(ChatList.Row r) {
        open(r.id(), r.kind(), r.title());
    }

    /** Row {@code id} of {@code kind}, called {@code name}, opened (a row or a favorite). */
    private void open(String id, ChatList.Kind kind, String name) {
        switch (kind) {
            case SERVER -> {
                Chat s = svc.chat(id);
                if (s != null) onSpaceOpened.accept(s);
                openSpace(id);
            }
            case OFFER -> kept.ask(() -> chatList.open(id));
            case UNJOINED -> spaces.join(id, name);
            case FOLDER -> {
                String folder = id.substring(FolderView.PREFIX.length());
                afterDrawn = folderView::focus;
                kept.move(s -> s.openFolder(folder));
            }
            case CHAT -> {
                Chat c = svc.chat(id);
                if (c == null) return;
                selectedId = c.id();
                onOpen.accept(c);
            }
        }
    }

    /** Opens the next/previous visible chat (Alt+↓ / Alt+↑). */
    public void move(int delta, boolean unreadOnly) {
        boolean folder = !channels.isOpen() && foldersOpen();
        List<ChatList.Row> rowsNow = folder ? folderView.rows() : channels.isOpen() ? channels.rows() : items;
        if (rowsNow.isEmpty()) return;
        int idx = -1;
        for (int i = 0; i < rowsNow.size(); i++) if (rowsNow.get(i).id().equals(selectedId)) idx = i;
        for (int step = 1; step <= rowsNow.size(); step++) {
            int i = Math.floorMod(idx + delta * step, rowsNow.size());
            if (idx < 0) i = delta > 0 ? step - 1 : rowsNow.size() - step;
            ChatList.Row r = rowsNow.get(i);
            if (r.kind() == ChatList.Kind.CHAT && (!unreadOnly || r.unread())) {
                openRow(r);
                if (folder) folderView.reveal(i);
                else if (channels.isOpen()) channels.scrollTo(i);
                else list.scrollTo(i);
                return;
            }
        }
    }

    /** The view goes: the core tells it nothing more. A core already gone has nothing to stop. */
    public void dispose() {
        try {
            chatList.onChanged(null);
        } catch (RuntimeException gone) {
            System.err.println("The chat list not let go: " + gone);
        }
    }

    /** The row {@code id} on show (the inbox, a server's channels or a folder), or null. */
    ChatList.@Nullable Row row(String id) {
        List<ChatList.Row> shown = channels.isOpen() ? channels.rows() : foldersOpen() ? folderView.rows() : items;
        return shown.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
    }
}
