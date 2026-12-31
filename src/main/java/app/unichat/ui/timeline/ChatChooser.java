package app.unichat.ui.timeline;

import org.jspecify.annotations.Nullable;
import app.unichat.api.Forwards;
import app.unichat.service.ChatService;
import app.unichat.ui.SearchFields;
import app.unichat.ui.chats.ChatLine;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Shortcuts;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Choosing chats to send to, of any network and as many as wanted: a search (the ⌘K's), the chats one can write in, a
 * check each (a click, Space or Enter), and how many are chosen. For forwarding and for sending a capture. Which
 * chats, and what's said of them, are the core's ({@link Forwards#targets}).
 */
final class ChatChooser {
    private static final double LIST_HEIGHT = 260;

    private final ChatService svc;
    private final Forwards forwards;
    private final Set<String> chosen = new LinkedHashSet<>();
    private final TextField search = new TextField();
    private final ListView<Forwards.Target> list;
    private final Label count = new Label();
    private final Consumer<List<String>> changed;

    /** {@code changed}: told what's chosen whenever it changes (a send button follows it). */
    ChatChooser(ChatService svc, Forwards forwards, String searchText, Consumer<List<String>> changed) {
        this.svc = svc;
        this.forwards = forwards;
        this.changed = changed;
        search.setPromptText(searchText);
        search.setAccessibleText(searchText);
        ObservableList<Forwards.Target> shown = FXCollections.observableArrayList(forwards.targets(""));
        list = new ListView<>(shown);
        list.getStyleClass().add("forward-chats");
        list.setPrefHeight(LIST_HEIGHT);
        count.getStyleClass().add("settings-help");
        Consumer<Forwards.@org.jspecify.annotations.Nullable Target> toggle = c -> {
            if (c == null) return;
            if (!chosen.remove(c.chatId())) chosen.add(c.chatId());
            sync();
        };
        list.setCellFactory(v -> new ChatCell(toggle));
        list.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (Shortcuts.action(e, KeyState.of(KeyState.Zone.CHOICE)) == KeyAction.CHOOSE) {
                toggle.accept(list.getSelectionModel().getSelectedItem());
                e.consume();
            }
        });
        search.textProperty().addListener((o, a, q) -> {
            shown.setAll(forwards.targets(q));
            if (!shown.isEmpty()) list.getSelectionModel().select(0);
        });
        search.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            KeyAction a = Shortcuts.action(e, SearchFields.state(search));
            if (a == KeyAction.TO_LIST) {
                list.requestFocus();
                if (list.getSelectionModel().isEmpty()) list.getSelectionModel().select(0);
                e.consume();
            } else if (a == KeyAction.CHOOSE) {
                toggle.accept(list.getSelectionModel().getSelectedItem());
                e.consume();
            }
        });
        sync();
    }

    Node search() { return SearchFields.clearable(search); }

    Node list() { return list; }

    Label count() { return count; }

    /** The chats chosen, in the order they were. */
    List<String> chosen() { return List.copyOf(chosen); }

    void focus() { search.requestFocus(); }

    private void sync() {
        count.setText(forwards.chosen(chosen.size()));
        for (Node n : list.lookupAll(".list-cell")) if (n instanceof ChatCell cell) cell.sync();
        changed.accept(chosen());
    }

    /** A chat to choose: its check, picture, name and network. */
    private final class ChatCell extends ListCell<Forwards.Target> {
        private final CheckBox check = new CheckBox();
        private final ChatLine line = new ChatLine(svc);
        private final HBox row;

        ChatCell(Consumer<Forwards.@org.jspecify.annotations.Nullable Target> toggle) {
            check.setFocusTraversable(false);
            check.setOnAction(e -> toggle.accept(getItem()));
            HBox.setHgrow(line, Priority.ALWAYS);
            row = new HBox(10, check, line);
            row.setAlignment(Pos.CENTER_LEFT);
            setOnMouseClicked(e -> {
                if (getItem() != null && e.getClickCount() == 1 && e.getTarget() != check && !check.isHover()) toggle.accept(getItem());
            });
        }

        @Override
        protected void updateItem(Forwards.Target t, boolean empty) {
            super.updateItem(t, empty);
            app.unichat.support.Drawing.run(() -> draw(t, empty));
        }

        private void draw(Forwards.@Nullable Target t, boolean empty) {
            if (empty || t == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            line.show(t.picture(), t.title(), t.network()); // as the core sent it: a row costs it no call
            sync();
            setGraphic(row);
        }

        /** Its check, and what a screen reader says, as chosen now. */
        void sync() {
            Forwards.Target t = getItem();
            if (t == null) return;
            boolean on = chosen.contains(t.chatId());
            check.setSelected(on);
            setAccessibleText(on ? t.chosenA11y() : t.notChosenA11y());
        }
    }
}
