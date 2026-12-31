package app.unichat.ui.chats;

import app.unichat.api.Commands.Offer;
import app.unichat.ui.SearchFields;
import app.unichat.model.Chat;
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

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * ⌘K / Ctrl+K palette, drawing what the core offers for what's typed ({@code Commands.find}): a chat (archived ones
 * too) to jump to, or a command; choosing one hands it back ({@code run}).
 */
public final class CommandBar extends VBox {
    private final TextField field = new TextField();
    private final ObservableList<Offer> items = FXCollections.observableArrayList();
    private final ListView<Offer> list = new ListView<>(items);
    private final Function<String, List<Offer>> find;
    private final Consumer<Offer> run;
    private final Runnable close;

    public CommandBar(MediaSource media, Function<String, List<Offer>> find, Consumer<Offer> run, Runnable close) {
        this.find = find;
        this.run = run;
        this.close = close;
        getStyleClass().addAll("command-bar", "card");
        setMaxSize(560, 440);
        field.setPromptText(I18n.t("commandBar.prompt"));
        field.getStyleClass().add("command-field");
        list.getStyleClass().add("command-list");
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(Offer it, boolean empty) {
                super.updateItem(it, empty);
                app.unichat.support.Drawing.run(() -> draw(it, empty));
            }

            private void draw(@Nullable Offer it, boolean empty) {
                if (empty || it == null) {
                    setGraphic(null);
                    return;
                }
                Chat chat = it.chat(); // as found: a row costs the core no call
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

    private void filter(String q) {
        items.setAll(find.apply(q));
        if (!items.isEmpty()) list.getSelectionModel().select(0);
    }

    private void run(@Nullable Offer it) {
        if (it == null) return;
        close.run();
        run.accept(it);
    }
}
