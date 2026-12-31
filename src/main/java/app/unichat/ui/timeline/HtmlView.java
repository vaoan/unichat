package app.unichat.ui.timeline;

import app.unichat.api.MessageTree;
import app.unichat.api.MessageTree.Block;
import app.unichat.api.MessageTree.Bullets;
import app.unichat.api.MessageTree.Link;
import app.unichat.api.MessageTree.Part;
import app.unichat.api.MessageTree.Picture;
import app.unichat.api.MessageTree.Spoiler;
import app.unichat.api.MessageTree.Style;
import app.unichat.api.MessageTree.Table;
import app.unichat.api.MessageTree.Text;
import app.unichat.ui.Theme;
import app.unichat.ui.emoji.EmojiInline;
import app.unichat.ui.media.MessageMedia;

import javafx.scene.Node;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Separator;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.TextFlow;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/**
 * Draws what a message says as the core gives it ({@link MessageTree}): its parts in order, the inline ones running
 * together in a flow, each block on its own. The tree holds only what may be drawn; this only lays it out.
 */
final class HtmlView {
    private static final double LIST_INDENT = 22;
    private static final double QUOTE_INSET = 20;

    private final MessageMedia media;
    private final Consumer<String> openLink;
    private final IntConsumer reveal;
    /** The veils drawn so far, in reading order: the core knows each by that. */
    private int veils;

    private HtmlView(MessageMedia media, Consumer<String> openLink, IntConsumer reveal) {
        this.media = media;
        this.openLink = openLink;
        this.reveal = reveal;
    }

    /** {@code parts} drawn {@code width} wide; {@code reveal} tells the core the n-th veil drawn (from 0) was pressed. */
    static Node of(List<Part> parts, double width, MessageMedia media, Consumer<String> openLink, IntConsumer reveal) {
        VBox root = new VBox(4);
        root.getStyleClass().add("html");
        root.setMaxWidth(width);
        new HtmlView(media, openLink, reveal).contents(parts, root, width);
        return root;
    }

    /** Blocks stack in {@code target}; parts between them run together in a flow, opened when the first of them arrives. */
    private static final class Blocks {
        final VBox target;
        final double width;
        @Nullable TextFlow run;

        Blocks(VBox target, double width) {
            this.target = target;
            this.width = width;
        }

        void inline(Node n) {
            if (run == null) {
                run = new TextFlow();
                run.getStyleClass().add("message-text");
                run.setLineSpacing(Theme.lineSpacing());
                run.setMaxWidth(width);
                target.getChildren().add(run);
            }
            run.getChildren().add(n);
        }

        void block(Node n) {
            run = null;
            target.getChildren().add(n);
        }
    }

    private void contents(List<Part> parts, VBox target, double width) {
        Blocks b = new Blocks(target, width);
        for (Part p : parts) part(p, b);
    }

    private void part(Part p, Blocks b) {
        switch (p) {
            case Text t -> { for (Node n : EmojiInline.nodes(t.text(), run -> styled(run, t.style()))) b.inline(n); }
            case Link l -> b.inline(RichText.link(l.label(), l.url(), openLink, b.width));
            case Picture pic -> picture(pic, b);
            case Spoiler s -> spoiler(s, b);
            case Block block -> block(block, b);
            case Bullets list -> list(list, b);
            case Table table -> table(table, b);
            case MessageTree.Rule _ -> b.block(new Separator());
        }
    }

    private static javafx.scene.text.Text styled(String s, Style style) {
        javafx.scene.text.Text t = new javafx.scene.text.Text(s);
        t.getStyleClass().add("msg-text");
        if (style.bold()) t.getStyleClass().add("bold");
        if (style.italic()) t.getStyleClass().add("italic");
        if (style.code()) t.getStyleClass().add("code");
        t.setUnderline(style.underline());
        t.setStrikethrough(style.strike());
        StringBuilder css = new StringBuilder();
        if (style.scale() != 1) css.append("-fx-font-size: ").append(style.scale()).append("em;");
        if (style.color() != null) css.append("-fx-fill: ").append(style.color()).append(';');
        if (!css.isEmpty()) t.setStyle(css.toString());
        return t;
    }

    private void block(Block block, Blocks b) {
        switch (block.kind()) {
            case PARAGRAPH -> nested(block.parts(), b, null, b.width);
            case PRE -> nested(block.parts(), b, "html-pre", b.width);
            case QUOTE -> {
                VBox box = new VBox(6);
                box.getStyleClass().add("html-quote");
                String color = block.color();
                if (color != null && !Theme.highContrast()) box.setStyle("-fx-border-color: transparent transparent transparent " + color + ";");
                box.setMaxWidth(b.width);
                contents(block.parts(), box, b.width - QUOTE_INSET);
                if (!box.getChildren().isEmpty()) b.block(box);
            }
        }
    }

    private void nested(List<Part> parts, Blocks b, @Nullable String style, double width) {
        VBox box = new VBox(4);
        if (style != null) box.getStyleClass().add(style);
        contents(parts, box, width);
        if (!box.getChildren().isEmpty()) b.block(box);
    }

    private void list(Bullets list, Blocks b) {
        VBox box = new VBox(2);
        int n = 0;
        for (MessageTree.Item item : list.items()) {
            n++;
            VBox inner = new VBox(2);
            contents(item.parts(), inner, b.width - LIST_INDENT);
            Label mark = new Label(list.numbered() ? n + "." : "•");
            mark.setMinWidth(javafx.scene.control.Control.USE_PREF_SIZE);
            mark.getStyleClass().add("html-mark");
            box.getChildren().add(new HBox(6, mark, inner));
        }
        b.block(box);
    }

    private void table(Table table, Blocks b) {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("html-table");
        grid.setHgap(12);
        grid.setVgap(4);
        int widest = table.rows().stream().mapToInt(r -> r.cells().size()).max().orElse(1);
        double cell = (b.width - 12 * (widest - 1)) / Math.max(1, widest);
        int rows = 0;
        for (MessageTree.Row row : table.rows()) {
            int col = 0;
            for (MessageTree.Cell c : row.cells()) {
                VBox inner = new VBox(2);
                inner.setMaxWidth(cell);
                contents(c.parts(), inner, cell);
                grid.add(inner, col++, rows);
            }
            rows++;
        }
        b.block(grid);
    }

    private void picture(Picture pic, Blocks b) {
        if (pic.inline()) b.inline(media.inlinePicture(pic.url(), pic.height(), pic.alt()));
        else b.block(media.htmlPicture(pic.url(), b.width, pic.height(), pic.ratio()));
    }

    /**
     * Hidden until asked for, as whoever wrote it wanted. Asked for, the core keeps it shown and gives the row again with
     * what it hides in its place: kept in the nodes, it was veiled again each time the row was drawn.
     */
    private void spoiler(Spoiler s, Blocks b) {
        Hyperlink veil = new Hyperlink(s.veil());
        veil.getStyleClass().addAll("msg-link", "html-spoiler");
        b.inline(veil);
        int which = veils++;
        veil.setOnAction(a -> reveal.accept(which));
    }

    /** A plain message's parts (text and links only) as the nodes of one running line, {@code width} wide. */
    static List<Node> line(List<Part> parts, Consumer<String> openLink, double width) {
        List<Node> out = new ArrayList<>();
        for (Part p : parts) {
            if (p instanceof Link l) out.add(RichText.link(l.label(), l.url(), openLink, width));
            else if (p instanceof Text t) out.addAll(EmojiInline.nodes(t.text(), run -> styled(run, t.style())));
        }
        return out;
    }
}
