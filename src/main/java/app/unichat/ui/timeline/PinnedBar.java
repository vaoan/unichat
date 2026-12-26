package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * The open chat's pinned messages, on a bar under its header, as Telegram has it: always in view however far back they
 * are, "1 de 3" when there are several. The core says what it shows and which pin ({@link Timeline#pins}); a click goes
 * to the one shown and the bar moves on to the next; its ✕ unpins it.
 */
final class PinnedBar {
    private final Timeline timeline;
    private final HBox box;
    private final Label title = new Label();
    private final Label count = new Label();
    private final Label preview = new Label();
    private final Button go;
    private final Button unpin;
    private @Nullable String chatId;

    /** {@code reveal}: goes to the message, by its id, once the core found it (loading its history if it must). */
    PinnedBar(Timeline timeline, Consumer<String> reveal, Consumer<String> toast) {
        this.timeline = timeline;
        title.getStyleClass().add("pinned-title");
        count.getStyleClass().add("pinned-count");
        preview.getStyleClass().add("pinned-preview");
        preview.setMinWidth(0);
        HBox top = new HBox(6, title, count);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox texts = new VBox(1, top, preview);
        texts.setMinWidth(0);
        go = new Button(null, new HBox(10, Icons.icon(Icons.PIN, 16), texts));
        go.getStyleClass().add("pinned-go");
        go.setMaxWidth(Double.MAX_VALUE);
        go.setAlignment(Pos.CENTER_LEFT);
        go.setMnemonicParsing(false);
        HBox.setHgrow(go, Priority.ALWAYS);
        go.setOnAction(e -> {
            String chat = chatId;
            if (chat == null) return;
            var _ = timeline.goToPin(chat).whenComplete((id, err) -> Platform.runLater(() -> {
                if (!chat.equals(chatId)) return; // another chat opened meanwhile: its own
                if (err != null) toast.accept(app.unichat.support.Errors.message(err));
                else reveal.accept(id);
            }));
        });
        unpin = Icons.iconButton(Icons.CLOSE, I18n.t("pinned.unpin"), () -> {
            String chat = chatId;
            if (chat != null) timeline.unpin(chat);
        });
        unpin.getStyleClass().add("pinned-unpin");
        box = new HBox(4, go, unpin);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("pinned-bar");
        Nodes.show(box, false);
    }

    Node node() { return box; }

    /** The chat opened (null: none), its bar as the core draws it. */
    void show(@Nullable String shown) {
        this.chatId = shown;
        redraw();
    }

    /** Chat {@code chat}'s pins changed: drawn again if it's the one shown. FX thread. */
    void changed(String chat) {
        if (chat.equals(chatId)) redraw();
    }

    private void redraw() {
        String chat = chatId;
        Timeline.PinsView v = chat == null ? null : timeline.pins(chat);
        Nodes.show(box, v != null);
        if (v == null) return;
        title.setText(v.title());
        count.setText(v.count());
        Nodes.show(count, !v.count().isEmpty());
        preview.setText(v.preview());
        go.setAccessibleText(v.goA11y());
        unpin.setAccessibleText(v.unpin());
    }
}
