package app.unichat.ui.chats;

import app.unichat.ui.LetGo;
import app.unichat.api.ChatList;
import app.unichat.api.WindowState.Place;
import app.unichat.api.WindowState.View;
import app.unichat.model.Network;
import app.unichat.service.ChatService;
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
import java.util.function.BooleanSupplier;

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
    private final FilterBar filterBar;
    private @Nullable String selectedId;
    private boolean updating;
    /** The server row the keyboard is on, if any (it opens on Enter, not on arrowing). */
    private @Nullable String arrowedRow;
    /** The chat the keyboard arrowed onto in a list, opened while the keyboard stays there to arrow on. */
    private @Nullable String arrowedChat;
    /** A server's channels, covering the list while open. */
    private final SpaceChannelsView channels;
    private final javafx.scene.control.Button newChat = Icons.iconButton(Icons.PLUS, I18n.t("chatList.newChat"), () -> choose("newChat"));
    private final RowMenus menus;
    private final FolderView folderView;
    /** The drawing asked for: once per change, whatever asked (the core, a move told, the window's own redraw). */
    private final FxCoalescer redraw = new FxCoalescer(this::refresh);
    /**
     * What to do once a drawing shows where the person went (focus there). The core hears a move after the draws already
     * asked, so a draw of the place before it (a change of the core's, the window's own redraw) doesn't use it up.
     */
    private @Nullable AfterDrawn afterDrawn;
    private Runnable onDrawn = () -> { };
    /** The core's choice of the folders (the rail's). */
    private static final String FOLDERS = "view:" + View.FOLDERS.name();
    /** A drawing was asked for while the window was hidden. */
    private boolean staleWhileHidden;

    /**
     * {@code kept}: where the core keeps this window, told each move; {@code menus}: the window's list in the core,
     * drawn as it says, with its menus.
     */
    public ChatListPane(ChatService svc, KeptPlace kept, RowMenus menus) {
        this.svc = svc;
        this.kept = kept;
        this.chatList = menus.list();
        this.menus = menus;
        this.tiles = new FavoriteTiles(svc, t -> open(t.rowId(), t.kind()), menus::menu);
        getStyleClass().add("chat-list-pane");

        Node header = buildHeader();
        Node searchBox = buildSearchBox();
        filterBar = new FilterBar(this::choose);
        configureList();
        accountRow.getStyleClass().addAll("chip-row", "account-row");
        accountRow.setAccessibleText(I18n.t("chatList.accounts"));
        channels = new SpaceChannelsView(menus, this::newCell, this::openRow, this::arrowOnto, this::rowMenu, this::closeSpace);
        folderView = new FolderView(menus, this::newCell, this::openRow, this::arrowOnto,
                id -> kept.move(s -> s.openFolder(id)), this::rowMenu);
        folderView.setOnLeave(() -> {
            afterDrawn = new AfterDrawn(() -> !foldersOpen(), list::requestFocus);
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

    /** Goes under the list, whether the inbox or a server's channels are showing. */
    public void setFooter(Node footer) {
        getChildren().add(footer);
    }

    private Node buildHeader() {
        title.getStyleClass().add("pane-title");
        Region headerSpacer = new Region();
        HBox.setHgrow(headerSpacer, Priority.ALWAYS);
        newChat.setTooltip(new javafx.scene.control.Tooltip(I18n.t("chatList.newChatTip", Shortcuts.keysOf(app.unichat.api.KeyAction.NEW_CHAT))));
        HBox header = new HBox(6, title, headerSpacer, newChat);
        header.getStyleClass().add("chat-list-header");
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private Node buildSearchBox() {
        search.setPromptText(I18n.t("chatList.searchPrompt", Shortcuts.keysOf(app.unichat.api.KeyAction.COMMAND_BAR)));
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
        KeyedSelection keyed = KeyedSelection.of(list);
        list.getSelectionModel().selectedItemProperty().addListener((o, a, c) -> {
            if (updating) return;
            arrowedRow = c != null && c.kind() != ChatList.Kind.CHAT ? c.id() : null;
            // After the list has finished selecting: opening redraws and reselects it, and doing that while the
            // list is still telling its own listeners about the click made JavaFX fail (IndexOutOfBoundsException).
            if (c != null && list.isFocused() && c.kind() == ChatList.Kind.CHAT) Platform.runLater(() -> {
                // A press opens its row itself (ChatRowCell): only an arrow onto it opens here.
                if (list.getSelectionModel().getSelectedItem() == c && keyed.byKeys()) arrowOnto(c);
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

    /** Tells the core choice {@code id} (a filter, an account, new chat, recover; a rail button): the folders chosen get the keyboard once drawn. */
    public void choose(String id) {
        if (FOLDERS.equals(id)) afterDrawn = new AfterDrawn(this::foldersOpen, folderView::focus);
        kept.ask(() -> chatList.choose(id));
    }

    /** Shows network {@code n} (null for all) and its account {@code accountId} (null for all of it), as the commands do. */
    public void showNetwork(@Nullable Network n, @Nullable String accountId) {
        kept.move(s -> s.showNetwork(n, accountId));
    }

    /** Shows list {@code v} over the network shown (the archive a chat opened from a search is in). */
    public void show(View v) {
        kept.move(s -> s.show(v));
    }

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
        if (list.getSelectionModel().isEmpty() && !items.isEmpty()) {
            updating = true; // NOPMD: UnusedAssignment, read by the listeners the change below fires: somewhere to start, not opened
            list.getSelectionModel().select(0);
            updating = false;
        }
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
        draws.incrementAndGet();
        // Read before the place: a search typed after it (here, on this thread) can't be in it, and one whose move ends
        // while the place is read would otherwise be written back over by the older text.
        boolean typing = searching.get() > 0;
        Place p = kept.place();
        ChatList.ChatListView v = chatList.view();
        place.set(p);
        if (!typing) echoSearch(p.search());
        boolean folders = p.view() == View.FOLDERS;
        String server = v.header() != null && p.spaceId() != null ? p.spaceId() : null;
        updating = true;
        try {
            ListRows.show(items, server == null && !folders ? v.rows() : List.of(), ChatList.Row::id);
            channels.draw(server, server == null ? null : v.header(), v.rows(), v.empty(), this::selectInList);
        } finally {
            updating = false;
        }
        if (!folders) folderView.draw(null, null, List.of(), "");
        else if (server == null) drawFolders(p, v);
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
        AfterDrawn after = afterDrawn;
        if (after != null && after.shown().getAsBoolean()) {
            afterDrawn = null;
            after.then().run();
        }
        onDrawn.run();
    }

    /** How many times the list was asked of the core and drawn: a test's seam, an idle window draws it no more. */
    private final AtomicInteger draws = new AtomicInteger();

    public int draws() { return draws.get(); }

    /** The search box as the place has it, written without telling the core again. */
    private void echoSearch(String text) {
        if (search.getText().equals(text)) return;
        echoing = true; // NOPMD: UnusedAssignment, read by the listener the change below fires
        try {
            search.setText(text);
        } finally {
            echoing = false;
        }
    }

    /** The folders' names, with the list's own actions among them, or one folder's chats. */
    private void drawFolders(Place p, ChatList.ChatListView v) {
        folderView.draw(p.folderId(), v.header(), v.rows(), v.empty());
        if (v.header() == null) folderView.drawActions(chatList.menu(ChatList.HEADER));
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
        afterDrawn = channelsShown(id);
        kept.move(s -> s.openSpace(id));
    }

    /** What {@link #afterDrawn} waits for ({@code shown}, asked of each drawing) and does then. */
    private record AfterDrawn(BooleanSupplier shown, Runnable then) {}

    /** The keyboard on server {@code id}'s channels, once a drawing shows them. */
    private AfterDrawn channelsShown(String id) {
        return new AfterDrawn(() -> id.equals(channels.openId()), channels::focusList);
    }

    /** The keyboard in folder {@code id}, once a drawing shows it. */
    private AfterDrawn folderShown(String id) {
        return new AfterDrawn(() -> id.equals(folderView.openId()), folderView::focus);
    }

    /** Back to the list, on the server you came from. */
    private void closeSpace() {
        String was = channels.openId();
        afterDrawn = new AfterDrawn(() -> !channels.isOpen(), () -> backOn(was));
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
        afterDrawn = new AfterDrawn(this::foldersOpen, folderView::focus);
        kept.move(s -> s.show(View.FOLDERS));
    }

    /** Goes into the folder called {@code name} (snapshot diagnostics). */
    public void showFolder(String name) {
        svc.folders().stream().filter(f -> f.name().equals(name)).findFirst().ifPresent(f -> {
            afterDrawn = folderShown(f.id());
            kept.move(s -> s.openFolder(f.id()));
        });
    }

    public boolean foldersOpen() { return place.get().view() == View.FOLDERS; }

    /**
     * Row {@code rowId}'s menu as the core offers it now, or null for none (a channel to join, a server to add, one gone);
     * a folder's question gives the keyboard back to the folders.
     */
    @Nullable ContextMenu menuFor(String rowId) {
        return menus.menu(rowId, rowId.startsWith(ChatList.FOLDER_PREFIX) ? folderView::focus : () -> { });
    }

    /** The menu of a row, if it has one. */
    @Nullable ContextMenu rowMenu(ChatList.Row r) {
        return menuFor(r.id());
    }

    private java.util.function.Consumer<String> onChatAsked = id -> { };

    /** Told each chat row chosen, before the core is asked to open it (the window draws it again, at its newest). */
    public void setOnChatAsked(java.util.function.Consumer<String> l) { onChatAsked = l; }

    /** Chat {@code id} chosen as from the list (the command bar's search): the core opens it, an archived one in the archive. */
    public void openChatRow(String id) {
        open(id, ChatList.Kind.CHAT);
    }

    /** Row {@code r} clicked or chosen: the core opens it (a chat, a server's channels, a folder's chats; joins or adds the others). */
    void openRow(ChatList.Row r) {
        open(r.id(), r.kind());
    }

    /** Chat row {@code r} arrowed onto in a list: opened, the keyboard left in the list to arrow on ({@link #arrowedOnto(String)}). */
    void arrowOnto(ChatList.Row r) {
        open(r.id(), r.kind(), true);
    }

    /**
     * Whether chat {@code id}, now drawn, was arrowed onto in a list (its keyboard stays there): once, a chat opened any
     * other way after it takes the keyboard to its message box.
     */
    public boolean arrowedOnto(@Nullable String id) {
        boolean was = id != null && id.equals(arrowedChat);
        arrowedChat = null;
        return was;
    }

    /** Row {@code id} of {@code kind} opened (a row or a favorite): told to the core, the keyboard where it leads once drawn. */
    private void open(String id, ChatList.Kind kind) {
        open(id, kind, false);
    }

    /** The same, {@code arrowed} onto with the keyboard (a chat then leaves the keyboard in the list). */
    private void open(String id, ChatList.Kind kind, boolean arrowed) {
        arrowedChat = arrowed && kind == ChatList.Kind.CHAT ? id : null;
        switch (kind) {
            case SERVER -> {
                arrowedRow = id;
                afterDrawn = channelsShown(id);
            }
            case FOLDER -> afterDrawn = folderShown(id);
            case CHAT -> {
                selectedId = id;
                onChatAsked.accept(id);
            }
            // Nothing moves here: the core says what comes of it. Each its own case: CodeQL reads only a case's first label.
            case OFFER -> { }
            case UNJOINED -> { }
        }
        kept.ask(() -> chatList.open(id));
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
        LetGo.quietly("The chat list", () -> chatList.onChanged(null));
    }

    /** The row {@code id} on show (the inbox, a server's channels or a folder), or null. */
    ChatList.@Nullable Row row(String id) {
        List<ChatList.Row> shown = channels.isOpen() ? channels.rows() : foldersOpen() ? folderView.rows() : items;
        return shown.stream().filter(r -> r.id().equals(id)).findFirst().orElse(null);
    }
}
