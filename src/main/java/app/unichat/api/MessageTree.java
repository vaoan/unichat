package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * What a message says, as the core gives it to every window: a tree of the few things a window may draw, never HTML.
 * Its HTML (a stranger's) or its own formatting is read by the core alone: what could act or reach out on its own
 * (scripts, frames, pictures outside the person's server, links that aren't web pages, a colour that isn't one) never
 * gets into it, and no part is deeper than {@link #MAX_DEPTH}. Inline parts run together in a line, as text does; a
 * block starts on a line of its own.
 */
public final class MessageTree {
    /** Far deeper than any real message, far shallower than a window's stack can take: past it, only the text. */
    public static final int MAX_DEPTH = 64;

    private MessageTree() {}

    /** One part of what a message says. */
    public sealed interface Part permits Text, Link, Picture, Spoiler, Block, Bullets, Table, Rule {}

    /**
     * How text looks, inherited from what's around it: bold, italic, underlined, struck, as code, its size (1 as the
     * message's) and its colour ({@code #rrggbb}, null for the message's own).
     */
    public record Style(boolean bold, boolean italic, boolean underline, boolean strike, boolean code, double scale,
                        @Nullable String color) {
        /** As the message's text. */
        public static final Style PLAIN = new Style(false, false, false, false, false, 1, null);

        public Style bolder() { return new Style(true, italic, underline, strike, code, scale, color); }

        public Style slanted() { return new Style(bold, true, underline, strike, code, scale, color); }

        public Style underlined() { return new Style(bold, italic, true, strike, code, scale, color); }

        public Style struck() { return new Style(bold, italic, underline, true, code, scale, color); }

        public Style coded() { return new Style(bold, italic, underline, strike, true, scale, color); }

        public Style scaled(double s) { return new Style(bold, italic, underline, strike, code, s, color); }

        public Style colored(String c) { return new Style(bold, italic, underline, strike, code, scale, c); }
    }

    /** Text, inline, as written: a line break is {@code "\n"}. Its emoji a window draws as it draws emoji. */
    public record Text(String text, Style style) implements Part {}

    /** A link to a web page ({@code url}, http or https only), inline: what it says ({@code label}), as written. */
    public record Link(String label, String url) implements Part {}

    /**
     * A picture from the person's server ({@code url}, {@code mxc://} only): {@code inline} in the line (an emoticon) at
     * {@code height} pixels, or a block at most {@code height} tall, its shape {@code ratio} (width over height, 0 when
     * not said); {@code alt} what it shows, for a screen reader.
     */
    public record Picture(String url, boolean inline, double height, double ratio, String alt) implements Part {}

    /** Text its writer hid until asked for, inline: the veil's words ({@code veil}) and what it hides ({@code hidden}). */
    public record Spoiler(String veil, List<Part> hidden) implements Part {}

    /** What a block is: a paragraph (headings too: their text's style says so), preformatted text, or a quote. */
    public enum BlockKind { PARAGRAPH, PRE, QUOTE }

    /** A block of its own: its kind, its colour ({@code #rrggbb}: a quote's line, null for none) and what's in it. */
    public record Block(BlockKind kind, @Nullable String color, List<Part> parts) implements Part {}

    /** A list, numbered or with bullets: each item's parts. */
    public record Bullets(boolean numbered, List<Item> items) implements Part {}

    /** One item of a list. */
    public record Item(List<Part> parts) {}

    /** A table: its rows, each with its cells. */
    public record Table(List<Row> rows) implements Part {}

    /** A table's row. */
    public record Row(List<Cell> cells) {}

    /** A table's cell: whether it heads its column, and what's in it. */
    public record Cell(boolean head, List<Part> parts) {}

    /** A line across. */
    public record Rule() implements Part {}
}
