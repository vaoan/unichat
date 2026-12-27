package app.unichat.ui.timeline;

import app.unichat.api.Forwards;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Shortcuts;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.List;
import java.util.function.Consumer;

/**
 * "Reenviar": to which chats, of any network and as many as wanted, and what the copies say about where they came from
 * (who, the chat, when), starting from Ajustes' choice, with the line itself shown as it will go. A sheet in the
 * window's overlay, like the rest of the app's questions; what it asks and offers, and the forward, are the core's
 * ({@link Forwards}), whose bar follows it.
 */
public final class ForwardSheet {
    private static final double WIDTH = 460;

    private final ChatService svc;
    private final Forwards forwards;
    private final Consumer<Node> show;
    private final Runnable hide;

    public ForwardSheet(ChatService svc, Forwards forwards, Consumer<Node> show, Runnable hide) {
        this.svc = svc;
        this.forwards = forwards;
        this.show = show;
        this.hide = hide;
    }

    /**
     * Asks where {@code messages} (in the order they go) of {@code from} go; {@code sent} runs when they start going,
     * {@code after} once the sheet closes, however.
     */
    public void open(List<Message> messages, Chat from, Runnable sent, Runnable after) {
        if (messages.isEmpty()) return;
        List<String> ids = messages.stream().map(Message::id).toList();
        Forwards.ForwardSheet sheet = forwards.forwardSheet(from.id(), ids);
        Label title = new Label(sheet.title());
        title.getStyleClass().add("sheet-title");
        Button go = new Button(sheet.send());
        ChatChooser chats = new ChatChooser(svc, forwards, sheet.search(), to -> go.setDisable(to.isEmpty()));

        Saying saying = new Saying(sheet, says -> forwards.preview(from.id(), ids, says));

        Button cancel = new Button(sheet.cancel());
        cancel.getStyleClass().add("secondary-button");
        cancel.setCancelButton(true);
        cancel.setOnAction(e -> hide.run());
        go.getStyleClass().add("primary-button");
        go.setDefaultButton(true);
        go.setOnAction(e -> {
            List<String> says = saying.chosen();
            List<String> to = chats.chosen();
            hide.run();
            forwards.forward(from.id(), ids, to, says);
            sent.run();
        });
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        HBox buttons = new HBox(10, chats.count(), grow, cancel, go);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox card = new VBox(12, title, chats.search(), chats.list(), saying.label, saying.boxes, saying.preview);
        if (saying.gifs != null) card.getChildren().add(saying.gifs);
        card.getChildren().add(buttons);
        card.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (Shortcuts.action(e, KeyState.of(KeyState.Zone.SHEET)) == KeyAction.SEND && !go.isDisabled()) {
                go.fire(); // ⌘Enter sends from anywhere in the sheet; Enter alone chooses a chat
                e.consume();
            }
        });
        card.getStyleClass().addAll("card", "folder-dialog", "forward-sheet");
        card.setPrefWidth(WIDTH);
        card.sceneProperty().addListener((o, a, scene) -> {
            if (scene == null) Platform.runLater(after);
        });
        show.accept(new Group(card));
        Platform.runLater(chats::focus);
    }

    /** What the copies say about where they came from: the core's choices, and the line as it will go. */
    private static final class Saying {
        final List<CheckBox> says = new java.util.ArrayList<>();
        final Label label;
        /** On as many lines as they need: at 160 % text they were cut to "Quién lo escr…". */
        final javafx.scene.layout.FlowPane boxes = new javafx.scene.layout.FlowPane(14, 8);
        final Label preview = new Label();
        /** Only when a GIF that came as a video goes: as a real GIF where a video wouldn't play by itself. */
        final @org.jspecify.annotations.Nullable CheckBox gifs;
        final java.util.function.Function<List<String>, String> previewed;

        /** {@code previewed}: the line the copies will say with what's chosen, the core's. */
        Saying(Forwards.ForwardSheet sheet, java.util.function.Function<List<String>, String> previewed) {
            this.previewed = previewed;
            label = new Label(sheet.sayLabel());
            label.getStyleClass().add("settings-label");
            for (Forwards.Option o : sheet.says()) {
                CheckBox b = box(o);
                b.setMinWidth(Region.USE_PREF_SIZE);
                b.selectedProperty().addListener((obs, a, v) -> refresh());
                says.add(b);
                boxes.getChildren().add(b);
            }
            Forwards.Option g = sheet.gifs();
            gifs = g == null ? null : box(g);
            if (gifs != null) gifs.setWrapText(true);
            preview.getStyleClass().add("forward-preview");
            preview.setWrapText(true);
            preview.setMinHeight(Region.USE_PREF_SIZE);
            refresh();
        }

        private static CheckBox box(Forwards.Option o) {
            CheckBox b = new CheckBox(o.label());
            b.setUserData(o.id());
            b.setSelected(o.on());
            return b;
        }

        void refresh() {
            preview.setText(previewed.apply(chosen()));
        }

        /** The ids chosen. */
        List<String> chosen() {
            List<String> out = new java.util.ArrayList<>();
            for (CheckBox b : says) if (b.isSelected()) out.add((String) b.getUserData());
            if (gifs != null && gifs.isSelected()) out.add((String) gifs.getUserData());
            return out;
        }
    }
}
