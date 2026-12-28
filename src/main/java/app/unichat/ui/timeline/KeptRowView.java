package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

/**
 * How a kept text looks above a chat, as the core gives it ({@link Timeline.KeptRow}, {@link Timeline.KeptHeaderRow}):
 * a muted bubble on its sender's side, with who and which day on the first of a group, what it said and the time. Every
 * text a stranger wrote is a {@link Label}'s plain text, never HTML nor a link; nothing in it reacts to a click, a double
 * click or a right click. What shows, and how much of it, is the core's.
 */
final class KeptRowView {
    private KeptRowView() {}

    /** A kept row or its header drawn, {@code maxBubble} a bubble's widest; null for any other row. */
    static @Nullable Node node(Timeline.Row row, double maxBubble) {
        if (row instanceof Timeline.KeptHeaderRow h) return header(h);
        if (row instanceof Timeline.KeptRow k) return row(k, maxBubble);
        return null;
    }

    /** What a screen reader says for a kept row or its header, as the core words it; null for any other row. */
    static @Nullable String describe(Timeline.Row row) {
        if (row instanceof Timeline.KeptHeaderRow h) return h.a11y();
        if (row instanceof Timeline.KeptRow k) return k.a11y();
        return null;
    }

    /** The header above them: where they were kept, and what can't be done with them. */
    private static Node header(Timeline.KeptHeaderRow h) {
        Label t = new Label(h.title());
        t.getStyleClass().add("kept-title");
        Label hint = wrapping(h.hint(), "kept-hint");
        VBox box = new VBox(t, hint);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("kept-header");
        return box;
    }

    private static Node row(Timeline.KeptRow row, double maxBubble) {
        Pos side = row.mine() ? Pos.TOP_RIGHT : Pos.TOP_LEFT;
        Label text = wrapping(row.text(), "kept-text");
        text.setMaxWidth(maxBubble);
        Label time = new Label(row.time());
        time.getStyleClass().add("kept-time");
        VBox bubble = new VBox(text, time);
        bubble.getStyleClass().add("kept-bubble");
        bubble.setMaxWidth(maxBubble);
        bubble.setAlignment(side);
        VBox column = new VBox();
        column.setAlignment(side);
        if (row.first()) {
            Label who = new Label(row.heading());
            who.getStyleClass().add("kept-sender");
            column.getChildren().add(who);
        }
        column.getChildren().add(bubble);
        HBox line = new HBox(column);
        line.setAlignment(side);
        line.getStyleClass().add("kept-row");
        if (row.last()) line.getStyleClass().add("group-last");
        return line;
    }

    /** A label that wraps and is as tall as its lines, never cut. */
    private static Label wrapping(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        l.getStyleClass().add(style);
        return l;
    }
}
