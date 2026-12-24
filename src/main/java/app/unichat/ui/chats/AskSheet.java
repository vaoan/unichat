package app.unichat.ui.chats;

import app.unichat.api.MenuItem.Ask;
import app.unichat.support.Errors;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The question a menu item asks first, as the core words it ({@link Ask}: a name to write, or a yes or no), in the
 * window's overlay like the rest of the app (a separate window would take the focus). The answer goes to the core, which
 * may refuse it: its reason shows under the question and the sheet stays.
 */
public final class AskSheet {
    private static final double WIDTH = 420;
    private final Consumer<Node> show;
    private final Runnable hide;
    private final Consumer<String> say;

    /** {@code say}: what the window says in a toast (a choice without a question the core refused). */
    public AskSheet(Consumer<Node> show, Runnable hide, Consumer<String> say) {
        this.show = show;
        this.hide = hide;
        this.say = say;
    }

    /** Tells the window {@code text} (a refusal), on the FX thread. */
    void say(Throwable refused) {
        String text = Errors.message(refused);
        Platform.runLater(() -> say.accept(text));
    }

    /**
     * Asks {@code ask}, and gives the answer ("" for a plain yes) to {@code answer}; the sheet closes once the core took it.
     * {@code after} runs however the sheet closes (also Esc or a click outside): it's where the focus goes back.
     */
    public void ask(Ask ask, Function<String, CompletableFuture<Void>> answer, Runnable after) {
        VBox card = new VBox();
        Label question = new Label(ask.question());
        question.getStyleClass().add("sheet-title");
        question.setWrapText(true);
        Label refused = new Label();
        refused.getStyleClass().add("login-error");
        refused.setWrapText(true);
        Nodes.show(refused, false);
        Button cancel = new Button(ask.cancel());
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> hide.run());
        Button confirm = new Button(ask.confirm());
        confirm.getStyleClass().add(ask.danger() ? "danger-button" : "primary-button");
        String prompt = ask.field();
        @Nullable TextField field = prompt == null ? null : new TextField(ask.initial());
        Control focus = field == null ? cancel : field;
        // The focus starts here, so a screen reader says what's being asked (and, once refused, why) as it lands.
        if (field == null) cancel.setAccessibleHelp(question.getText());
        confirm.setOnAction(e -> {
            confirm.setDisable(true);
            var _ = answer.apply(field == null ? "" : field.getText()).whenComplete((v, err) -> Platform.runLater(() -> {
                confirm.setDisable(false);
                boolean open = card.getScene() != null;
                if (err == null) {
                    if (open) hide.run(); // closed meanwhile, another sheet may be there now: it isn't this answer's
                    return;
                }
                if (!open) {
                    say(err);
                    return;
                }
                refused.setText(Errors.message(err));
                Nodes.show(refused, true);
                refused.setAccessibleText(refused.getText());
                focus.setAccessibleHelp(field == null ? question.getText() + " " + refused.getText() : refused.getText());
                focus.requestFocus();
            }));
        });
        if (field != null) {
            field.setAccessibleText(prompt);
            confirm.setDefaultButton(true);
            field.setOnAction(e -> confirm.fire());
            card.getChildren().addAll(question, field, refused, buttons(cancel, confirm));
        } else {
            card.getChildren().addAll(question, refused, buttons(cancel, confirm));
        }
        open(card, after, focus);
    }

    private static HBox buttons(Button... buttons) {
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox row = new HBox(10, grow);
        row.getChildren().addAll(buttons);
        return row;
    }

    private void open(VBox card, Runnable after, Node focus) {
        card.getStyleClass().addAll("card", "folder-dialog", "ask-sheet");
        card.setPrefWidth(WIDTH);
        card.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) Platform.runLater(after);
        });
        // In a Group: the overlay stretches a Region to the window's height, and this is a small question.
        show.accept(new Group(card));
        Platform.runLater(focus::requestFocus);
    }
}
