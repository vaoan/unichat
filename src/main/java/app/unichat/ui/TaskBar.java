package app.unichat.ui;

import app.unichat.api.Bars.TaskAction;
import app.unichat.api.Bars.TaskLine;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * The one look of the bars on top of the window that follow work going on (sending files, forwarding, protecting a
 * photo, exploring a chat's past), so they read alike: a picture or icon | what's done, and the file and chat (a link)
 * under it, at a fixed width | the bar, with the step it's at under it, taking the rest | the numbers (a big one, a small
 * one) at a fixed width | its buttons. Columns that never push each other: names and steps change all the time. What
 * they say is the core's ({@link TaskLine}, from the window's bars): each bar draws it in its own look; one left empty is
 * hidden, and a bar the core says nothing of is.
 */
public abstract class TaskBar extends HBox {
    /** The picture or icon's side. */
    protected static final int LEAD = 36;

    protected final StackPane lead = new StackPane();
    protected final Label what = new Label();
    /** Beside the chat's link: the file going, say. */
    protected final Label detail = new Label();
    protected final Hyperlink where = new Hyperlink();
    protected final ProgressBar bar = new ProgressBar(0);
    protected final Label stage = new Label();
    protected final Label big = new Label();
    protected final Label small = new Label();
    private final HBox detailRow = new HBox(4, detail, where);
    private final VBox numbers = new VBox(0, big, small);
    private final HBox actions = new HBox(4);
    /** Its buttons by the core's id, kept while they're offered: the focus stays on one as the line is drawn again. */
    private final Map<String, Button> buttons = new LinkedHashMap<>();
    /** What a press and the chat's link do: tell the core, open the chat. */
    private Hands hands = new Hands((task, action) -> { }, chat -> { });
    private @Nullable String chatId;

    /** What the bar does with a button pressed ({@code act}: the line's id and the button's) and its chat's link. */
    public record Hands(BiConsumer<String, String> act, Consumer<String> openChat) {}
    /** {@code kind}: the bar's own style class. */
    @SuppressWarnings("this-escape") // a JavaFX node styles and fills itself as it's built; the bars only add to it
    @SuppressFBWarnings(value = "MC_OVERRIDABLE_METHOD_CALL_IN_CONSTRUCTOR", justification = "how a JavaFX pane is filled (as its NOPMD says)")
    protected TaskBar(String kind) {
        super(10);
        getStyleClass().addAll("audio-bar", "task-bar", kind);
        setAlignment(Pos.CENTER_LEFT);
        lead.getStyleClass().add("upload-thumb");
        lead.setMinSize(LEAD, LEAD);
        lead.setPrefSize(LEAD, LEAD);
        lead.setMaxSize(LEAD, LEAD);

        what.getStyleClass().add("audio-who");
        detail.getStyleClass().add("audio-time");
        where.getStyleClass().add("upload-where");
        where.setOnAction(e -> {
            String id = chatId;
            if (id != null) hands.openChat().accept(id);
        });
        for (Region r : new Region[] {what, detail, where, stage}) r.setMinWidth(0);
        detail.setMaxWidth(260);
        detailRow.setAlignment(Pos.CENTER_LEFT);
        VBox texts = new VBox(0, what, detailRow);
        texts.setAlignment(Pos.CENTER_LEFT);
        fixedEm(texts, 24);

        stage.getStyleClass().add("audio-time");
        bar.setMaxWidth(Double.MAX_VALUE);
        Showing.spinWhileSeen(bar); // ExploreBar's and CloakBar's move with no count
        bar.setMinWidth(80);
        VBox middle = new VBox(3, bar, stage);
        middle.setAlignment(Pos.CENTER_LEFT);
        middle.setMinWidth(80);
        setHgrow(middle, Priority.ALWAYS);

        big.getStyleClass().add("upload-percent");
        small.getStyleClass().add("audio-time");
        // The column is fixed, and "falta menos de un minuto" didn't fit it with Linux's wider fonts: it goes on two
        // lines there rather than end in "…".
        small.setWrapText(true);
        small.setMinHeight(USE_PREF_SIZE);
        numbers.setAlignment(Pos.CENTER_LEFT);
        fixedEm(numbers, 10);
        actions.setAlignment(Pos.CENTER_LEFT);
        getChildren().addAll(lead, texts, middle, numbers, actions); // NOPMD: ConstructorCallsOverridableMethod, how a JavaFX pane is filled
    }

    /** Its buttons, at the end: a bar that still draws itself (forwards, until the core says them). */
    protected void actions(Node... nodes) {
        actions.getChildren().setAll(nodes);
    }

    /** What a press and the chat's link do from now. */
    public void use(Hands h) {
        hands = h;
    }

    /** Draws {@code line} (null: the core says nothing of this bar, which hides). FX thread. */
    public final void show(@Nullable TaskLine line) {
        Nodes.show(this, line != null);
        if (line == null) return;
        lead(line);
        what.setText(line.what());
        detail.setText(line.detail());
        where.setText(line.where());
        where.setAccessibleText(line.whereA11y().isEmpty() ? null : line.whereA11y());
        chatId = line.chatId();
        stage.setText(line.stage());
        big.setText(line.count());
        small.setText(line.countDetail());
        Double done = line.done();
        Nodes.show(bar, done != null);
        bar.setProgress(done == null ? 0 : done < 0 ? ProgressBar.INDETERMINATE_PROGRESS : done);
        drawActions(line);
        speak(line.a11y());
        tidy();
    }

    private void drawActions(TaskLine line) {
        List<Node> shown = new ArrayList<>();
        Map<String, Button> kept = new LinkedHashMap<>();
        for (TaskAction a : line.actions()) {
            Button b = buttons.get(a.id());
            if (b == null) {
                b = button(a);
                String task = line.id();
                b.setOnAction(e -> hands.act().accept(task, a.id()));
            }
            if (b.getGraphic() == null) b.setText(a.label()); // a cross keeps its label as its tip
            b.setAccessibleText(a.a11y());
            b.setDisable(!a.enabled());
            kept.put(a.id(), b);
            shown.add(b);
        }
        buttons.clear();
        buttons.putAll(kept);
        if (!actions.getChildren().equals(shown)) actions.getChildren().setAll(shown);
    }

    /** A button for {@code a}, in this bar's look (a cross, or its words). */
    protected Button button(TaskAction a) {
        Button b = new Button(a.label());
        b.getStyleClass().add("secondary-button");
        return b;
    }

    /** What leads the bar: {@code line}'s icon. */
    protected void lead(TaskLine line) {
        lead.getChildren().setAll(Icons.icon(icon(line.icon()), 20));
    }

    /** The icon the core names. */
    protected static String icon(String name) {
        return switch (name) {
            case "video" -> Icons.PLAY;
            case "done" -> Icons.CHECK;
            case "failed" -> Icons.ERROR;
            case "download" -> Icons.DOWNLOAD;
            case "archive" -> Icons.ARCHIVE;
            case "shield" -> Icons.SHIELD;
            case "chat" -> Icons.CHAT;
            default -> Icons.FILE;
        };
    }

    /** What a screen reader hears of it: on the bar itself, where the person can reach it. */
    protected void speak(String a11y) {
        bar.setAccessibleText(a11y);
    }

    /** Hides what has nothing to say (the file and chat line, the numbers), after the texts are set. */
    protected void tidy() {
        Nodes.show(detailRow, !detail.getText().isEmpty() || !where.getText().isEmpty());
        Nodes.show(detail, !detail.getText().isEmpty());
        Nodes.show(where, !where.getText().isEmpty());
        Nodes.show(stage, !stage.getText().isEmpty());
        Nodes.show(small, !small.getText().isEmpty());
        Nodes.show(numbers, !big.getText().isEmpty() || !small.getText().isEmpty());
    }

    /** Exactly {@code em} times the text size wide, following the text size as it changes. */
    private void fixedEm(Region r, double em) {
        javafx.beans.binding.DoubleBinding w = javafx.beans.binding.Bindings.createDoubleBinding(
                () -> em * what.getFont().getSize(), what.fontProperty());
        r.minWidthProperty().bind(w);
        r.prefWidthProperty().bind(w);
        r.maxWidthProperty().bind(w);
    }
}
