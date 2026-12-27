package app.unichat.ui.timeline;

import app.unichat.model.SavedText;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import app.unichat.support.Formats;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;

/**
 * How a kept text looks above a chat ({@link KeptTexts}): a muted bubble on its sender's side, with who and which day on
 * the first of a group, what it said and the time. Every text a stranger wrote is a {@link Label}'s plain text, never
 * HTML nor a link; nothing in it reacts to a click, a double click or a right click.
 */
final class KeptRowView {
    /** The most of a kept text drawn or read out. */
    static final int MAX_TEXT = 4_000;
    /** The most of a sender's name drawn, as a computer's name is ({@code cloud/VaultView.label}). */
    static final int MAX_NAME = 64;

    private KeptRowView() {}

    /** The header above them: where they were kept, and what can't be done with them. */
    static Node header(String title) {
        Label t = new Label(title);
        t.getStyleClass().add("kept-title");
        Label hint = wrapping(I18n.t("kept.hint"), "kept-hint");
        VBox box = new VBox(t, hint);
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("kept-header");
        return box;
    }

    static Node row(app.unichat.api.Timeline.KeptRow row, double maxBubble) {
        SavedText t = row.line().text();
        Label text = wrapping(text(t), "kept-text");
        text.setMaxWidth(maxBubble);
        Label time = new Label(Formats.time(t.at(), ZoneId.systemDefault()));
        time.getStyleClass().add("kept-time");
        VBox bubble = new VBox(text, time);
        bubble.getStyleClass().add("kept-bubble");
        bubble.setMaxWidth(maxBubble);
        bubble.setAlignment(t.mine() ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        VBox column = new VBox();
        column.setAlignment(t.mine() ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        if (row.first()) {
            Label who = new Label(sender(t) + " · " + Formats.daySeparator(t.at(), Instant.now(), ZoneId.systemDefault()));
            who.getStyleClass().add("kept-sender");
            column.getChildren().add(who);
        }
        column.getChildren().add(bubble);
        HBox line = new HBox(column);
        line.setAlignment(t.mine() ? Pos.TOP_RIGHT : Pos.TOP_LEFT);
        line.getStyleClass().add("kept-row");
        if (row.last()) line.getStyleClass().add("group-last");
        return line;
    }

    /** What it said, at most {@link #MAX_TEXT} characters (a stranger's text can be any length), cut with "…" between whole characters. */
    static String text(SavedText t) {
        return Lines.cut(t.text(), MAX_TEXT);
    }

    /** Who said it, on one line: the person, or the sender's name as it was kept, at most {@link #MAX_NAME} characters. */
    static String sender(SavedText t) {
        return t.mine() ? I18n.t("common.you") : Lines.cut(Lines.one(t.from()), MAX_NAME);
    }

    /** When it was said, in full: its day and time. */
    static String when(Instant at) {
        ZoneId zone = ZoneId.systemDefault();
        return Formats.daySeparator(at, Instant.now(), zone) + " " + Formats.time(at, zone);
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
