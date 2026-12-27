package app.unichat.service;

import app.unichat.api.MessageTree;
import app.unichat.api.MessageTree.Block;
import app.unichat.api.MessageTree.BlockKind;
import app.unichat.api.MessageTree.Bullets;
import app.unichat.api.MessageTree.Link;
import app.unichat.api.MessageTree.Part;
import app.unichat.api.MessageTree.Picture;
import app.unichat.api.MessageTree.Spoiler;
import app.unichat.api.MessageTree.Style;
import app.unichat.api.MessageTree.Table;
import app.unichat.api.MessageTree.Text;
import app.unichat.api.Timeline.Shape;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A message's words as the tree every window draws ({@link MessageTrees}): what a stranger's HTML may become, and nothing more. */
class MessageTreesTest {
    @Test
    void itFindsEveryWebAddressAndOnlyThose() {
        assertEquals(List.of("https://a.example/v", "https://b.example/c.mp3", "https://c.example/d.ogg", "https://suelto.example/x"),
                MessageTrees.links("https://suelto.example/x\n<mx-reply><a href=\"https://citado.example/\">no</a></mx-reply>"
                        + "<blockquote><a href=\"https://a.example/v\">ver</a><a href=\"matrix:u/x\">no</a><a href=\"javascript:x\">no</a></blockquote>"
                        + "<audio src=\"https://b.example/c.mp3\"></audio><video><source src=\"https://c.example/d.ogg\"></video>"));
    }

    @Test
    void textKeepsItsStyleAndLinksAreWebPagesOnly() {
        List<Part> parts = MessageTrees.ofHtml("<b>hola</b> <a href=\"https://a.example/\">ver</a> <a href=\"javascript:alert(1)\">no</a>"
                + "<a href=\"javascript://%0aalert(1)\">tampoco</a>");
        assertEquals(List.of(new Text("hola", Style.PLAIN.bolder()), new Text(" ", Style.PLAIN), new Link("ver", "https://a.example/"),
                new Text(" ", Style.PLAIN), new Text("no", Style.PLAIN), new Text("tampoco", Style.PLAIN)), parts,
                "a link that isn't a web page is only its words");
    }

    @Test
    void whatCouldActOnItsOwnNeverGetsIn() {
        List<Part> parts = MessageTrees.ofHtml("<script>alert(1)</script><iframe src=\"https://x\"></iframe><style>*{}</style>"
                + "<img src=\"https://tracker.example/p.png\" alt=\"logo\" onerror=\"alert(1)\"><p onclick=\"x()\">ok</p>");
        assertEquals(List.of(new Text("logo", Style.PLAIN), new Block(BlockKind.PARAGRAPH, null, List.of(new Text("ok", Style.PLAIN)))),
                parts, "no script, frame or style; a picture from a site is only its words");
        assertFalse(parts.toString().contains("alert"));
    }

    @Test
    void picturesComeOnlyFromTheServerInTheLineOrAlone() {
        List<Part> parts = MessageTrees.ofHtml("<img data-mx-emoticon src=\"mxc://s/e\" alt=\":cat:\"><img src=\"mxc://s/p\" width=\"400\" height=\"200\">");
        assertEquals(new Picture("mxc://s/e", true, MessageTrees.EMOJI_SIZE, 0, ":cat:"), parts.get(0));
        assertEquals(new Picture("mxc://s/p", false, MessageTrees.PICTURE_MAX_HEIGHT, 2, ""), parts.get(1));
    }

    @Test
    void onlyPlainColoursAreKept() {
        List<Part> parts = MessageTrees.ofHtml("<span data-mx-color=\"#FF0000\">rojo</span><font color=\"red;background:url(x)\">no</font>"
                + "<blockquote data-mx-color=\"#00ff00\">cita</blockquote>");
        assertEquals(new Text("rojo", Style.PLAIN.colored("#FF0000")), parts.get(0));
        assertEquals(new Text("no", Style.PLAIN), parts.get(1), "anything else in a colour is dropped");
        assertEquals(new Block(BlockKind.QUOTE, "#00ff00", List.of(new Text("cita", Style.PLAIN))), parts.get(2));
    }

    @Test
    void headingsListsTablesRulesAndPreformattedText() {
        List<Part> parts = MessageTrees.ofHtml("<h1>T</h1><ol><li>a</li><li>b</li></ol><table><tr><th>x</th><td>y</td></tr></table><hr>"
                + "<pre>  dos  espacios\n</pre>");
        assertEquals(new Block(BlockKind.PARAGRAPH, null, List.of(new Text("T", Style.PLAIN.bolder().scaled(1.5)))), parts.get(0));
        Bullets list = assertInstanceOf(Bullets.class, parts.get(1));
        assertTrue(list.numbered());
        assertEquals(2, list.items().size());
        Table table = assertInstanceOf(Table.class, parts.get(2));
        assertTrue(table.rows().getFirst().cells().getFirst().head());
        assertEquals(List.of(new Text("x", Style.PLAIN.bolder())), table.rows().getFirst().cells().getFirst().parts());
        assertInstanceOf(MessageTree.Rule.class, parts.get(3));
        assertEquals(new Block(BlockKind.PRE, null, List.of(new Text("  dos  espacios\n", Style.PLAIN.coded()))), parts.get(4),
                "its spaces as written");
    }

    @Test
    void aSpoilerIsVeiledWithItsReason() {
        List<Part> parts = MessageTrees.ofHtml("<span data-mx-spoiler=\"final\">muere</span><span data-mx-spoiler>x</span>");
        assertEquals(new Spoiler(I18n.t("html.spoilerReason", "final"), List.of(new Text("muere", Style.PLAIN))), parts.get(0));
        assertEquals(I18n.t("html.spoiler"), ((Spoiler) parts.get(1)).veil());
    }

    @Test
    void aDeeplyNestedMessageIsOnlyTextPastTheLimit() {
        String html = "<div>".repeat(200) + "hondo" + "</div>".repeat(200);
        List<Part> parts = MessageTrees.ofHtml(html);
        int depth = 0;
        List<Part> at = parts;
        while (at.size() == 1 && at.getFirst() instanceof Block b) {
            depth++;
            at = b.parts();
        }
        assertTrue(depth <= MessageTree.MAX_DEPTH, "never deeper than the limit: " + depth);
        assertEquals(List.of(new Text("hondo", Style.PLAIN)), at);
    }

    @Test
    void tablesInsideTablesAreReadOnceEach() {
        int levels = 40; // read twice as often each level, 40 levels were 2^38 walks: the core hung
        String html = "<table><tr><td>".repeat(levels) + "x" + "</td></tr></table>".repeat(levels);
        List<Part> parts = assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), () -> MessageTrees.ofHtml(html), "read in a moment");
        assertTrue(parts(parts) <= 4L * levels, "as many parts as it has tables, give or take: " + parts(parts));
        Table outer = assertInstanceOf(Table.class, parts.getFirst());
        assertEquals(1, outer.rows().size(), "only its own row, never its nested tables'");
    }

    /** Every part in {@code parts}, inside blocks, tables and the rest too. */
    private static long parts(List<Part> parts) {
        long n = 0;
        for (Part p : parts) {
            n++;
            switch (p) {
                case Block b -> n += parts(b.parts());
                case Table t -> n += t.rows().stream().flatMap(r -> r.cells().stream()).mapToLong(c -> parts(c.parts())).sum();
                case Bullets l -> n += l.items().stream().mapToLong(i -> parts(i.parts())).sum();
                case Spoiler s -> n += parts(s.hidden());
                default -> { }
            }
        }
        return n;
    }

    @Test
    void charactersWrittenAsEntitiesAreCleanedAsTheyAreRead() {
        String marks = "&#x301;".repeat(500);
        List<Part> parts = MessageTrees.ofHtml("<a href=\"https://evil.example/\">factura&#x202E;fdp.exe</a> a" + marks
                + "<img src=\"https://x.example/p\" alt=\"b&#x202E;c\"><span data-mx-spoiler=\"d&#x202E;e\">f</span>");
        assertEquals(new Link("facturafdp.exe", "https://evil.example/"), parts.getFirst(), "no mark turns the link's words around");
        String all = parts.toString();
        assertFalse(all.contains("\u202E"), all);
        assertFalse(all.contains("\u0301".repeat(5)), "a letter keeps a few marks, never a flood");
        assertEquals(List.of("https://evil.example/"), MessageTrees.links("<a href=\"https://evil.example/&#x202E;\">x</a>"),
                "an address cleaned as read");
    }

    @Test
    void aPlainTextsOwnFormatting() {
        assertEquals(List.of(new Text("Escribe ", Style.PLAIN), new Text("login", Style.PLAIN.bolder()), new Text(" en ", Style.PLAIN),
                new Link("www.example.com", "https://www.example.com")), MessageTrees.ofText("Escribe **login** en www.example.com"));
    }

    private static Message message(MessageType type, String body) {
        Message m = new Message("$1", "!c", "@a", "Ana", false, Instant.EPOCH);
        m.setType(type);
        m.setBody(body);
        return m;
    }

    @Test
    void eachMessageHasItsShape() {
        assertEquals(Shape.JUMBO, MessageContents.of(message(MessageType.TEXT, "😂👍")).shape());
        Message reply = message(MessageType.TEXT, "😂");
        reply.setReplyToId("$0");
        assertEquals(Shape.WORDS, MessageContents.of(reply).shape(), "under a quote, words");
        Message deleted = message(MessageType.TEXT, "secreto");
        deleted.setDeleted(true);
        assertEquals(Shape.DELETED, MessageContents.of(deleted).shape());
        assertEquals(List.of(), MessageContents.of(deleted).words(), "nothing of what it said");
        Message photo = message(MessageType.IMAGE, "pie");
        photo.setMediaUrl("mxc://s/p");
        assertEquals(Shape.PICTURE, MessageContents.of(photo).shape());
        Message note = message(MessageType.AUDIO, "");
        note.setMediaUrl("mxc://s/a");
        assertEquals(Shape.AUDIO, MessageContents.of(note).shape());
        Message emote = message(MessageType.EMOTE, "saluda");
        assertEquals(List.of(new Text("* Ana saluda", Style.PLAIN)), MessageContents.of(emote).words());
        emote.setHtml("<b>saluda</b>");
        assertFalse(MessageContents.of(emote).blocks(), "an emote is its one line, whatever HTML it came with");
        Message formatted = message(MessageType.TEXT, "hola");
        assertFalse(MessageContents.of(formatted).blocks(), "plain text is one line");
        formatted.setHtml("<p>hola</p>");
        assertTrue(MessageContents.of(formatted).blocks(), "HTML is drawn as its blocks");
    }

    @Test
    void aMessagesLinksAreItsOwnThenItsPreviews() {
        Message m = message(MessageType.TEXT, "mira https://a.example/x y www.b.example");
        assertEquals(List.of("https://a.example/x", "https://www.b.example"), MessageContents.of(m).links());
        List<String> none = new ArrayList<>(MessageContents.of(message(MessageType.TEXT, "nada")).links());
        assertEquals(List.of(), none);
    }
}
