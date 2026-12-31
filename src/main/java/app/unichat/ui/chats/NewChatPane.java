package app.unichat.ui.chats;

import app.unichat.ui.LetGo;
import app.unichat.api.ChatList;
import app.unichat.api.NewChat;
import app.unichat.service.MediaSource;
import app.unichat.support.I18n;
import app.unichat.ui.Chips;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.KeptPlace;
import app.unichat.ui.ListRows;
import app.unichat.ui.Nodes;
import app.unichat.ui.SearchFields;
import javafx.scene.AccessibleAttribute;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * New chat as the core runs it ({@link NewChat}): this draws its networks, accounts, the contacts found and what it
 * says, and tells it what the person chose, typed and picked. One for the window's life, heard once; shown each time
 * the core puts the sheet in the window's place.
 */
public final class NewChatPane extends VBox {
    private final NewChat newChat;
    private final KeptPlace kept;
    private final MediaSource media;
    private final FlowPane networks = new FlowPane(6, 6);
    private final FlowPane accountRow = new FlowPane(6, 6);
    private final TextField search = new TextField();
    private final Label status = new Label();
    private final ListView<NewChat.ContactRow> list = new ListView<>();
    private final FxCoalescer redraw = new FxCoalescer(this::draw);
    /** True while the field is emptied for a sheet opened again: the core started afresh, nothing to tell it. */
    private boolean echoing;

    /** {@code close}: the person closed it (Esc), which the window tells the core. */
    public NewChatPane(NewChat newChat, KeptPlace kept, MediaSource media, Runnable close) {
        super(10);
        this.newChat = newChat;
        this.kept = kept;
        this.media = media;
        getStyleClass().addAll("new-chat-pane", "card");
        setMaxWidth(520);
        Label title = new Label(I18n.t("newChat.title"));
        title.getStyleClass().add("settings-title");

        search.getStyleClass().addAll("search-field", "new-chat-search");
        search.setPromptText(I18n.t("newChat.searchPrompt"));
        search.textProperty().addListener((o, a, b) -> { if (!echoing) kept.call(() -> newChat.search(b)); });
        search.setOnKeyPressed(e -> {
            switch (e.getCode()) {
                case ESCAPE -> close.run();
                case ENTER -> {
                    NewChat.ContactRow r = list.getSelectionModel().getSelectedItem();
                    if (r == null && !list.getItems().isEmpty()) r = list.getItems().getFirst();
                    if (r != null) pick(r);
                }
                case DOWN -> {
                    list.requestFocus();
                    if (list.getSelectionModel().isEmpty()) list.getSelectionModel().selectFirst();
                }
                default -> { return; }
            }
            e.consume();
        });

        status.getStyleClass().add("settings-help");
        status.setWrapText(true);
        list.getStyleClass().add("new-chat-list");
        list.setAccessibleText(I18n.t("newChat.contacts"));
        list.setCellFactory(v -> new Cell());
        list.setPrefHeight(320);
        list.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER && list.getSelectionModel().getSelectedItem() != null) {
                pick(list.getSelectionModel().getSelectedItem());
                e.consume();
            } else if (e.getCode() == KeyCode.ESCAPE) {
                close.run();
            }
        });
        setVgrow(list, Priority.ALWAYS);
        networks.setAccessibleText(I18n.t("newChat.network"));
        accountRow.setAccessibleText(I18n.t("newChat.account"));
        getChildren().addAll(title, networks, accountRow, SearchFields.clearable(search), status, list);
        newChat.onChanged(redraw::request);
    }

    /** The sheet shown again: the core started it afresh, so the field starts empty and the view is drawn. */
    public void open() {
        echoing = true; // NOPMD: UnusedAssignment, read by the listener the change below fires
        try {
            search.setText("");
        } finally {
            echoing = false;
        }
        draw();
    }

    public void focus() {
        search.requestFocus();
    }

    /** The window goes: the core tells this nothing more. A core already gone has nothing to stop. */
    public void dispose() {
        LetGo.quietly("New chat", () -> newChat.onChanged(null));
    }

    private void pick(NewChat.ContactRow r) {
        kept.call(() -> newChat.pick(r.id()));
    }

    private void draw() {
        NewChat.NewChatView v = newChat.view();
        chips(networks, v.networks(), "new-chat-network");
        chips(accountRow, v.accounts(), "new-chat-account");
        Nodes.show(accountRow, !v.accounts().isEmpty());
        search.setDisable(!v.searchable());
        search.setAccessibleText(v.searchA11y());
        ListRows.show(list.getItems(), v.rows(), NewChat.ContactRow::id);
        String said = v.status();
        status.setText(said == null ? "" : said);
        Nodes.show(status, said != null);
        // The status also goes with the search field, so a screen reader hears it where the focus is.
        search.setAccessibleHelp(said == null || said.isEmpty() ? null : said);
        search.notifyAccessibleAttributeChanged(AccessibleAttribute.HELP);
    }

    /**
     * {@code choices} as chips in {@code row}: the same ones only change which is on, so the one focused keeps the
     * keyboard; others are made again.
     */
    private void chips(FlowPane row, List<ChatList.Choice> choices, String style) {
        List<ChatList.Choice> drawn = row.getChildren().stream().map(n -> (ChatList.Choice) n.getUserData()).toList();
        boolean same = drawn.size() == choices.size();
        for (int i = 0; same && i < choices.size(); i++) {
            same = drawn.get(i).id().equals(choices.get(i).id()) && drawn.get(i).label().equals(choices.get(i).label());
        }
        if (same) {
            for (int i = 0; i < choices.size(); i++) {
                ((ToggleButton) row.getChildren().get(i)).setSelected(choices.get(i).on());
                row.getChildren().get(i).setUserData(choices.get(i));
            }
            return;
        }
        row.getChildren().clear();
        ToggleGroup group = new ToggleGroup();
        for (ChatList.Choice c : choices) {
            ToggleButton b = Chips.sticky(c.label(), group, c.on(), () -> kept.call(() -> newChat.choose(c.id())));
            b.getStyleClass().add(style);
            b.setAccessibleText(c.a11y());
            b.setUserData(c);
            row.getChildren().add(b);
        }
    }

    private final class Cell extends ListCell<NewChat.ContactRow> {
        private final Avatar avatar = new Avatar(30);
        private final Label name = new Label();
        private final Label detail = new Label();
        private final HBox box;

        Cell() {
            name.getStyleClass().add("contact-name");
            detail.getStyleClass().add("contact-detail");
            box = new HBox(10, avatar, new VBox(1, name, detail));
            box.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            getStyleClass().add("contact-row");
            setOnMouseClicked(e -> { if (!isEmpty() && getItem() != null) pick(getItem()); });
        }

        @Override
        protected void updateItem(NewChat.@Nullable ContactRow r, boolean empty) {
            super.updateItem(r, empty);
            app.unichat.support.Drawing.run(() -> draw(r, empty));
        }

        private void draw(NewChat.@Nullable ContactRow r, boolean empty) {
            if (empty || r == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            avatar.show(r.picture(), media);
            name.setText(r.name());
            detail.setText(r.detail());
            Nodes.show(detail, !r.detail().isEmpty());
            setGraphic(box);
            setAccessibleText(r.a11y()); // the core's words
        }
    }
}
