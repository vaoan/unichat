package app.unichat.ui.timeline;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.api.Forwards;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * Deleting messages for everyone asks twice, in the window's overlay: what goes ("“…” and 2 more") and then "Are you
 * sure?", with the safe answer focused both times, so neither a stray click nor Enter deletes. Only the second yes does.
 * The questions and the deleting are the core's ({@link Forwards#deleteFirst}).
 */
public final class DeleteSheet {
    private static final double WIDTH = 380;

    private final Forwards forwards;
    private final Consumer<Node> show;
    private final Runnable hide;

    /** {@code show} and {@code hide}: the window's overlay, as the forward sheet uses it. */
    public DeleteSheet(Forwards forwards, Consumer<Node> show, Runnable hide) {
        this.forwards = forwards;
        this.show = show;
        this.hide = hide;
    }

    /** Asks about deleting {@code messages} (in the chat's order) of {@code chat}; after the second yes the core deletes them and {@code deleted} runs. */
    void ask(List<Message> messages, Chat chat, Runnable deleted) {
        if (messages.isEmpty()) return;
        List<String> ids = messages.stream().map(Message::id).toList();
        VBox card = new VBox();
        card.getStyleClass().addAll("card", "folder-dialog", "delete-sheet");
        card.setPrefWidth(WIDTH);
        Forwards.Question first = forwards.deleteFirst(chat.id(), ids);
        Label preview = new Label(first.text());
        preview.getStyleClass().add("delete-preview");
        Button next = danger(first.go());
        next.setOnAction(e -> second(card, chat.id(), ids, deleted));
        fill(card, first, preview, next);
        show.accept(new Group(card)); // in a Group: the overlay stretches a Region to the window's height
    }

    private void second(VBox card, String chatId, List<String> ids, Runnable deleted) {
        Forwards.Question sure = forwards.deleteSure(chatId, ids);
        Button yes = danger(sure.go());
        yes.setOnAction(e -> {
            hide.run();
            deleted.run();
            var _ = forwards.delete(chatId, ids); // the core says how it went
        });
        fill(card, sure, new Label(sure.text()), yes);
    }

    /** The card's question, what it says, and its two answers: the safe one first, and focused. */
    private void fill(VBox card, Forwards.Question q, Label text, Button go) {
        Label title = new Label(q.title());
        title.getStyleClass().add("sheet-title");
        title.setWrapText(true);
        text.setWrapText(true);
        text.setMinHeight(Region.USE_PREF_SIZE);
        Button cancel = new Button(q.cancel());
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setAccessibleHelp(q.title() + " " + text.getText()); // the focus starts here: a screen reader says what's asked
        cancel.setOnAction(e -> hide.run());
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        card.getChildren().setAll(title, text, new HBox(10, grow, cancel, go));
        Platform.runLater(cancel::requestFocus);
    }

    private static Button danger(String text) {
        Button b = new Button(text);
        b.getStyleClass().add("danger-button");
        return b;
    }
}
