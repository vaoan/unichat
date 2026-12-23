package app.unichat.ui.chats;

import app.unichat.service.ChatFilter;
import app.unichat.ui.SearchFields;
import app.unichat.model.Chat;
import app.unichat.service.ChatReader;
import app.unichat.service.MediaSource;
import app.unichat.support.I18n;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.Objects;

/** ⌘K / Ctrl+K palette: jump to any chat (including archived) or run an app command. */
public final class CommandBar extends VBox {
    public record Command(String label, String hint, Runnable action) {}

    private record Item(String label, String hint, @Nullable Chat chat, @Nullable Runnable action) {}

    private final ChatReader chats;
    private final TextField field = new TextField();
    private final ObservableList<Item> items = FXCollections.observableArrayList();
    private final ListView<Item> list = new ListView<>(items);
    private final List<Command> commands;
    private final Consumer<Chat> openChat;
    private final Runnable close;

    public CommandBar(ChatReader chats, MediaSource media, List<Command> commands, Consumer<Chat> openChat, Runnable close) {
        this.chats = chats;
        this.commands = commands;
        this.openChat = openChat;
        this.close = close;
        getStyleClass().addAll("command-bar", "card");
        setMaxSize(560, 440);
        field.setPromptText(I18n.t("commandBar.prompt"));
        field.getStyleClass().add("command-field");
        list.getStyleClass().add("command-list");
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Item it, boolean empty) {
                super.updateItem(it, empty);
                if (empty || it == null) {
                    setGraphic(null);
                    return;
                }
                Chat chat = it.chat();
                if (chat != null) {
                    ChatLine line = new ChatLine(media);
                    line.show(chat, it.hint());
                    setGraphic(line);
                    return;
                }
                HBox row = new HBox(10);
                row.setAlignment(Pos.CENTER_LEFT);
                Label l = new Label(it.label());
                l.getStyleClass().add("command-label");
                Region grow = new Region();
                HBox.setHgrow(grow, Priority.ALWAYS);
                Label h = new Label(it.hint());
                h.getStyleClass().add("command-hint");
                row.getChildren().addAll(l, grow, h);
                setGraphic(row);
            }
        });
        list.setOnMouseClicked(e -> run(list.getSelectionModel().getSelectedItem()));
        field.textProperty().addListener((o, a, q) -> filter(q));
        field.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            switch (e.getCode()) {
                case DOWN -> {
                    list.getSelectionModel().selectNext();
                    e.consume();
                }
                case UP -> {
                    list.getSelectionModel().selectPrevious();
                    e.consume();
                }
                case ENTER -> {
                    run(list.getSelectionModel().getSelectedItem());
                    e.consume();
                }
                case ESCAPE -> {
                    close.run();
                    e.consume();
                }
                default -> { }
            }
        });
        setVgrow(list, Priority.ALWAYS);
        getChildren().addAll(SearchFields.clearable(field), list);
        filter("");
    }

    public void focus() {
        field.requestFocus();
    }

    /** Chats offered for {@code q}: never a space (a server/forum container, not a chat you can write in). */
    static List<Chat> chatsFor(List<Chat> all, String q) {
        return ChatFilter.writable(all, q, true).stream().limit(ChatFilter.normalize(q).isEmpty() ? 6 : 30).toList();
    }

    private void filter(String q) {
        String nq = ChatFilter.normalize(q);
        List<Item> out = new ArrayList<>();
        List<Chat> found = chatsFor(chats.chats(), q);
        for (Chat c : found) {
            out.add(new Item(c.title(), c.archived() ? I18n.t("commandBar.archivedIn", c.network().displayName()) : c.network().displayName(), c, null));
        }
        for (Command cmd : commands) {
            if (nq.isEmpty() || ChatFilter.normalize(cmd.label()).contains(nq)) out.add(new Item(cmd.label(), cmd.hint(), null, cmd.action()));
        }
        items.setAll(out);
        if (!items.isEmpty()) list.getSelectionModel().select(0);
    }

    private void run(@Nullable Item it) {
        if (it == null) return;
        close.run();
        Chat chat = it.chat();
        if (chat != null) openChat.accept(chat);
        else Objects.requireNonNull(it.action(), "an item without a chat is a command").run();
    }
}
