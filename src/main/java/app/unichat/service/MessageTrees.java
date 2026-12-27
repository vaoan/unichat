package app.unichat.service;

import app.unichat.api.MessageTree;
import app.unichat.api.MessageTree.Block;
import app.unichat.api.MessageTree.BlockKind;
import app.unichat.api.MessageTree.Bullets;
import app.unichat.api.MessageTree.Cell;
import app.unichat.api.MessageTree.Item;
import app.unichat.api.MessageTree.Link;
import app.unichat.api.MessageTree.Part;
import app.unichat.api.MessageTree.Picture;
import app.unichat.api.MessageTree.Row;
import app.unichat.api.MessageTree.Rule;
import app.unichat.api.MessageTree.Spoiler;
import app.unichat.api.MessageTree.Style;
import app.unichat.api.MessageTree.Table;
import app.unichat.api.MessageTree.Text;
import app.unichat.model.StrangerText;
import app.unichat.support.I18n;
import app.unichat.support.Urls;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.TextNode;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What a message says as a tree ({@link MessageTree}), for every window: its HTML read tag by tag the way a browser
 * would, knowing nothing of who wrote it, or its plain text with its own formatting ({@link MessageSpans}). What's
 * unknown gives its contents, and what could act or reach out on its own (scripts, frames, pictures outside the
 * person's server, links that aren't web pages, a colour that isn't one) doesn't get through. Pure, tested.
 */
public final class MessageTrees {
    private static final Set<String> SKIPPED = Set.of("mx-reply", "script", "style", "head", "title", "meta", "link", "iframe",
            "object", "embed", "noscript", "template", "video", "audio");
    private static final Set<String> BLOCKS = Set.of("p", "div", "section", "article", "header", "footer", "main", "nav", "aside",
            "center", "details", "summary", "figure", "figcaption", "dl", "dt", "dd", "address", "caption");
    /** At most this tall, a picture of its own. */
    static final double PICTURE_MAX_HEIGHT = 360;
    /** At most this tall, a picture said to be small is in the line, as an emoticon is. */
    static final double INLINE_PICTURE_MAX = 64;
    /** An emoticon's size when its HTML doesn't say. */
    static final double EMOJI_SIZE = 20;

    private int depth;
    /** Inside {@code <pre>}: the text whole, its spaces and lines kept. */
    private boolean pre;

    private MessageTrees() {}

    /** {@code html}'s tree. */
    public static List<Part> ofHtml(String html) {
        return read(html).parts();
    }

    /** What an HTML message says ({@code parts}) and the web addresses it leads to ({@code links}), from one reading. */
    public record Read(List<Part> parts, List<String> links) {}

    /** {@code html}'s tree and its links, parsed once: rows are built for every message at each change of the chat. */
    public static Read read(String html) {
        Element body = parsed(html);
        List<Part> out = new ArrayList<>();
        new MessageTrees().walk(body, out, Style.PLAIN);
        return new Read(List.copyOf(out), links(body));
    }

    /**
     * {@code html}'s body, its text and attributes cleaned as decoded ({@link StrangerText}): a character written as an
     * entity (U+202E as an entity, a flood of U+0301 as entities) is only ASCII until it's read, so the message's own cleaning
     * never saw it.
     */
    private static Element parsed(String html) {
        Element body = Jsoup.parseBodyFragment(html).body();
        for (Element e : body.getAllElements()) {
            for (org.jsoup.nodes.Attribute a : e.attributes()) a.setValue(StrangerText.clean(a.getValue()));
            for (TextNode t : e.textNodes()) t.text(StrangerText.clean(t.getWholeText()));
        }
        return body;
    }

    /** A plain text's tree: its web addresses as links, its bold, italic and code. */
    public static List<Part> ofText(String text) {
        List<Part> out = new ArrayList<>();
        for (MessageSpans.Span span : MessageSpans.tokenize(text)) {
            out.add(switch (span.kind()) {
                case LINK -> new Link(span.text(), Urls.href(span.text()));
                case BOLD -> new Text(span.text(), Style.PLAIN.bolder());
                case ITALIC -> new Text(span.text(), Style.PLAIN.slanted());
                case CODE -> new Text(span.text(), Style.PLAIN.coded());
                case TEXT -> new Text(span.text(), Style.PLAIN);
            });
        }
        return List.copyOf(out);
    }

    /** Every web address in {@code html}, written out or behind a link, and what its video and audio tags play. */
    public static List<String> links(String html) {
        return links(parsed(html));
    }

    /** The same of a body already parsed, which it changes (it's read last). */
    private static List<String> links(Element body) {
        body.select("mx-reply").remove();
        Set<String> out = new LinkedHashSet<>();
        for (Element e : body.select("a[href], video[src], audio[src], source[src]")) {
            String url = e.hasAttr("href") ? e.attr("href") : e.attr("src");
            if (isWeb(url)) out.add(url);
        }
        body.select("a").remove();
        out.addAll(Urls.in(body.wholeText()));
        return List.copyOf(out);
    }

    private static boolean isWeb(String url) {
        return url.matches("(?i)https?://\\S+");
    }

    /** Whether {@code p} runs in the line (text, a link, an emoticon, a veil) rather than standing as a block. */
    public static boolean inline(Part p) {
        return p instanceof Text || p instanceof Link || p instanceof Spoiler || (p instanceof Picture pic && pic.inline());
    }

    /** Each tag is one more call: past {@link MessageTree#MAX_DEPTH} what's inside is just its text, so no message can overflow a stack. */
    private void walk(Element parent, List<Part> out, Style style) {
        if (depth >= MessageTree.MAX_DEPTH) {
            String s = pre ? parent.wholeText() : parent.text();
            if (!s.isBlank()) out.add(new Text(s, style));
            return;
        }
        depth++;
        try {
            for (org.jsoup.nodes.Node child : parent.childNodes()) {
                if (child instanceof TextNode t) text(t, out, style);
                else if (child instanceof Element e && !SKIPPED.contains(e.normalName())) element(e, out, style);
            }
        } finally {
            depth--;
        }
    }

    /** Text with its web addresses as links; blank text only inside a line already going. */
    private void text(TextNode t, List<Part> out, Style style) {
        String s = pre ? t.getWholeText() : t.getWholeText().replaceAll("\\s+", " ");
        boolean running = !out.isEmpty() && inline(out.getLast());
        if (s.isBlank() && (!running || (!pre && s.isEmpty()))) return;
        for (MessageSpans.Span span : MessageSpans.addressSpans(s)) {
            out.add(span.kind() == MessageSpans.Kind.LINK ? new Link(span.text(), Urls.href(span.text())) : new Text(span.text(), style));
        }
    }

    private void element(Element e, List<Part> out, Style style) {
        String tag = e.normalName();
        if (BLOCKS.contains(tag)) {
            block(e, out, style, BlockKind.PARAGRAPH, null);
            return;
        }
        Style text = textStyle(tag, style);
        if (text != null) walk(e, out, text);
        else structure(e, out, style, tag);
    }

    /** How a tag of the text's own (bold, italic, code…) changes the style; null for any other tag. */
    private static @Nullable Style textStyle(String tag, Style style) {
        return switch (tag) {
            case "b", "strong", "th" -> style.bolder();
            case "i", "em", "cite", "dfn", "var" -> style.slanted();
            case "u", "ins" -> style.underlined();
            case "s", "del", "strike" -> style.struck();
            case "code", "kbd", "samp", "tt" -> style.coded();
            case "sub", "sup", "small" -> style.scaled(0.8);
            default -> null;
        };
    }

    /** Headings, quotes, lists, tables, links, pictures and the rest: what isn't only a change of style. */
    private void structure(Element e, List<Part> out, Style style, String tag) {
        switch (tag) {
            case "br" -> out.add(new Text("\n", style));
            case "h1" -> block(e, out, style.bolder().scaled(1.5), BlockKind.PARAGRAPH, null);
            case "h2" -> block(e, out, style.bolder().scaled(1.3), BlockKind.PARAGRAPH, null);
            case "h3" -> block(e, out, style.bolder().scaled(1.15), BlockKind.PARAGRAPH, null);
            case "h4", "h5", "h6" -> block(e, out, style.bolder(), BlockKind.PARAGRAPH, null);
            case "pre" -> pre(e, out, style.coded());
            case "blockquote" -> block(e, out, style, BlockKind.QUOTE, color(e.attr("background-color"), e.attr("data-mx-color"), e.attr("color")));
            case "ul", "ol" -> bullets(e, out, style, tag.equals("ol"));
            case "table" -> table(e, out, style);
            case "hr" -> out.add(new Rule());
            case "a" -> anchor(e, out, style);
            case "img" -> image(e, out, style);
            case "span", "font" -> span(e, out, style);
            default -> walk(e, out, style);
        }
    }

    private void block(Element e, List<Part> out, Style style, BlockKind kind, @Nullable String color) {
        List<Part> inside = new ArrayList<>();
        walk(e, inside, style);
        if (!inside.isEmpty()) out.add(new Block(kind, color, List.copyOf(inside)));
    }

    /** Preformatted: its spaces and lines as written, in code's style. */
    private void pre(Element e, List<Part> out, Style style) {
        boolean was = pre;
        pre = true;
        try {
            block(e, out, style, BlockKind.PRE, null);
        } finally {
            pre = was;
        }
    }

    private void bullets(Element e, List<Part> out, Style style, boolean numbered) {
        List<Item> items = new ArrayList<>();
        for (Element item : e.children()) {
            List<Part> inside = new ArrayList<>();
            walk(item, inside, style);
            items.add(new Item(List.copyOf(inside)));
        }
        out.add(new Bullets(numbered, List.copyOf(items)));
    }

    private void table(Element e, List<Part> out, Style style) {
        List<Row> rows = new ArrayList<>();
        for (Element row : ownRows(e)) {
            List<Cell> cells = new ArrayList<>();
            for (Element c : row.children()) {
                boolean head = c.normalName().equals("th");
                List<Part> inside = new ArrayList<>();
                walk(c, inside, head ? style.bolder() : style);
                cells.add(new Cell(head, List.copyOf(inside)));
            }
            rows.add(new Row(List.copyOf(cells)));
        }
        out.add(new Table(List.copyOf(rows)));
    }

    /**
     * The table's own rows: its {@code tr}s and those of its {@code thead}, {@code tbody} and {@code tfoot}. Never a table's
     * inside one of its cells, which that cell's walk reads: every row below, nested tables' too, read each nested
     * table again from each table around it, twice as many each level (35 levels in 500 bytes hung the core).
     */
    private static List<Element> ownRows(Element table) {
        List<Element> rows = new ArrayList<>();
        for (Element child : table.children()) {
            switch (child.normalName()) {
                case "tr" -> rows.add(child);
                case "thead", "tbody", "tfoot" -> child.children().stream().filter(r -> r.normalName().equals("tr")).forEach(rows::add);
                default -> { }
            }
        }
        return rows;
    }

    private void anchor(Element e, List<Part> out, Style style) {
        String url = e.attr("href");
        if (!isWeb(url)) {
            walk(e, out, style);
            return;
        }
        String label = e.text().isBlank() ? altsOf(e) : e.text();
        out.add(new Link(label.isBlank() ? url : label, url));
    }

    private static String altsOf(Element e) {
        StringBuilder s = new StringBuilder();
        for (Element img : e.select("img")) s.append(img.attr("alt"));
        return s.toString();
    }

    /** Only from the person's server: a picture from anywhere else would tell its site who read the message. */
    private static void image(Element e, List<Part> out, Style style) {
        String src = e.attr("src");
        String alt = e.attr("alt");
        if (!src.startsWith("mxc://")) {
            if (!alt.isBlank()) out.add(new Text(alt, style));
            return;
        }
        double h = number(e.attr("height"));
        if (e.hasAttr("data-mx-emoticon") || (h > 0 && h <= INLINE_PICTURE_MAX)) {
            out.add(new Picture(src, true, h > 0 ? Math.min(h, INLINE_PICTURE_MAX) : EMOJI_SIZE, 0, alt));
        } else {
            double w = number(e.attr("width")); // its shape before it loads, when the HTML says (a preview's size)
            out.add(new Picture(src, false, PICTURE_MAX_HEIGHT, w > 0 && h > 0 ? w / h : 0, alt));
        }
    }

    private static double number(String s) {
        try {
            double d = Double.parseDouble(s.trim());
            return Double.isFinite(d) ? d : 0;
        } catch (NumberFormatException ex) {
            return 0;
        }
    }

    private void span(Element e, List<Part> out, Style style) {
        if (e.hasAttr("data-mx-spoiler")) {
            String reason = e.attr("data-mx-spoiler");
            List<Part> hidden = new ArrayList<>();
            walk(e, hidden, style);
            out.add(new Spoiler(reason.isBlank() ? I18n.t("html.spoiler") : I18n.t("html.spoilerReason", reason), List.copyOf(hidden)));
            return;
        }
        String color = color(e.attr("data-mx-color"), e.attr("color"));
        walk(e, out, color == null ? style : style.colored(color));
    }

    /** The first that's a plain colour: these go into a style, and whoever wrote them isn't to be trusted with that. */
    private static @Nullable String color(String... candidates) {
        for (String c : candidates) if (c.matches("#[0-9A-Fa-f]{6}")) return c;
        return null;
    }
}
