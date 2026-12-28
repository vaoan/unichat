package app.unichat.service;

import app.unichat.api.Timeline;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

class ThreadRowsTest {
    private static final Instant DAY1 = Instant.parse("2026-10-20T10:00:00Z");

    private static Message msg(String sender, Instant t) {
        return new Message(sender + t, "!c", sender, sender, false, t);
    }

    @Test
    void groupsConsecutiveMessagesAndInsertsDaySeparators() {
        Message a1 = msg("@a", DAY1);
        Message a2 = msg("@a", DAY1.plusSeconds(60));
        Message b1 = msg("@b", DAY1.plusSeconds(120));
        Message a3 = msg("@a", DAY1.plusSeconds(86400));
        List<Timeline.Row> rows = new ThreadRows().build(List.of(a1, a2, b1, a3), List.of(), true, ZoneOffset.UTC, Instant.now());

        assertEquals(6, rows.size());
        assertInstanceOf(Timeline.DayRow.class, rows.get(0));
        Timeline.MessageRow r1 = (Timeline.MessageRow) rows.get(1);
        Timeline.MessageRow r2 = (Timeline.MessageRow) rows.get(2);
        Timeline.MessageRow r3 = (Timeline.MessageRow) rows.get(3);
        assertTrue(r1.first());
        assertFalse(r1.last());
        assertFalse(r2.first());
        assertTrue(r2.last());
        assertTrue(r3.first() && r3.last());
        assertInstanceOf(Timeline.DayRow.class, rows.get(4));
    }

    @Test
    void gapOverFiveMinutesOrSystemMessageBreaksGroup() {
        Message a1 = msg("@a", DAY1);
        Message a2 = msg("@a", DAY1.plusSeconds(301));
        Message sys = msg("@a", DAY1.plusSeconds(310));
        sys.setType(MessageType.SYSTEM);
        List<Timeline.Row> rows = new ThreadRows().build(List.of(a1, a2, sys), List.of(), true, ZoneOffset.UTC, Instant.now());
        assertTrue(((Timeline.MessageRow) rows.get(1)).last());
        assertTrue(((Timeline.MessageRow) rows.get(2)).first());
        assertTrue(((Timeline.MessageRow) rows.get(3)).first());
    }

    private static app.unichat.model.KeptLine kept(String id, String fromId, Instant at, String machine) {
        return new app.unichat.model.KeptLine(new app.unichat.model.SavedText(id, "!c", at, at, fromId, fromId, false, "texto " + id,
                false), machine);
    }

    @Test
    void keptRowsGoAboveOnlyAtTheChatsStart() {
        Instant old = DAY1.minusSeconds(86400 * 30L);
        List<app.unichat.model.KeptLine> kept = List.of(kept("$1", "@a", old, "pc"), kept("$2", "@a", old.plusSeconds(60), "pc"),
                kept("$3", "@b", old.plusSeconds(120), "pc"));
        List<Message> messages = List.of(msg("@a", DAY1), msg("@b", DAY1.plusSeconds(60)));
        assertEquals(new ThreadRows().build(messages, List.of(), true, ZoneOffset.UTC, Instant.now()), new ThreadRows().build(messages, kept, true, ZoneOffset.UTC, Instant.now()),
                "while the chat has older history here, nothing kept shows: it would be shown twice");
        List<Timeline.Row> rows = new ThreadRows().build(messages, kept, false, ZoneOffset.UTC, Instant.now());
        assertEquals(new Timeline.KeptHeaderRow(3, "pc"), rows.get(0), "the header first, saying where they came from");
        assertEquals(new Timeline.KeptRow(kept.get(0), true, false), rows.get(1));
        assertEquals(new Timeline.KeptRow(kept.get(1), false, true), rows.get(2), "grouped by sender, as messages are");
        assertEquals(new Timeline.KeptRow(kept.get(2), true, true), rows.get(3));
        assertInstanceOf(Timeline.DayRow.class, rows.get(4), "then the chat's own first day");
        assertEquals(new ThreadRows().build(messages, List.of(), true, ZoneOffset.UTC, Instant.now()), rows.subList(4, rows.size()), "the chat's rows as they were");
    }

    @Test
    void theHeaderNamesAComputerOnlyWhenAllCameFromIt() {
        Instant old = DAY1.minusSeconds(86400);
        assertEquals(new Timeline.KeptHeaderRow(2, null), new ThreadRows().build(List.of(), List.of(kept("$1", "@a", old, "pc"), kept("$2", "@a", old, "otro")), false, ZoneOffset.UTC, Instant.now()).getFirst());
        assertEquals(new Timeline.KeptHeaderRow(1, null), new ThreadRows().build(List.of(), List.of(new app.unichat.model.KeptLine(kept("$1", "@a", old, "pc").text(), null)), false, ZoneOffset.UTC, Instant.now()).getFirst(),
                "this computer's own");
        assertEquals(List.of(), new ThreadRows().build(List.of(), List.of(), false, ZoneOffset.UTC, Instant.now()), "nothing kept: no header");
    }

    @Test
    void keptRowsAreNeverMessageRows() {
        List<Message> messages = List.of(msg("@a", DAY1), msg("@b", DAY1.plusSeconds(60)));
        List<app.unichat.model.KeptLine> kept = List.of(kept("$1", "@a", DAY1.minusSeconds(600), "pc"),
                kept("$2", "@b", DAY1.minusSeconds(300), "pc"));
        List<Timeline.Row> rows = new ThreadRows().build(messages, kept, false, ZoneOffset.UTC, Instant.now());
        assertEquals(messages, rows.stream().filter(r -> r instanceof Timeline.MessageRow).map(r -> ((Timeline.MessageRow) r).message()).toList(),
                "every message row is one of the chat's");
        assertEquals(kept, rows.stream().filter(r -> r instanceof Timeline.KeptRow).map(r -> ((Timeline.KeptRow) r).line()).toList(),
                "the kept ones only as kept rows");
    }

    /** A window in another process gets a new copy of each message every time it asks: a row is the same by its content. */
    @Test
    void aCopyOfTheSameMessageIsTheSameRowSoNothingIsDrawnAgain() {
        Instant at = Instant.parse("2026-12-20T10:00:00Z");
        Message here = new Message("$1", "!c", "@a", "Ana", false, at);
        Message copy = new Message("$1", "!c", "@a", "Ana", false, at);
        here.setBody("hola");
        copy.setBody("hola");
        var a = new Timeline.MessageRow(here, true, true, here.revision(), MessageContents.of(here), look(here));
        var b = new Timeline.MessageRow(copy, true, true, copy.revision(), MessageContents.of(copy), look(copy));
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        copy.setBody("chao");
        assertNotEquals(a, new Timeline.MessageRow(copy, true, true, copy.revision(), MessageContents.of(copy), look(copy)), "a changed one is drawn again");
        assertNotEquals(a, new Timeline.MessageRow(here, true, false, here.revision(), MessageContents.of(here), look(here)), "so is one whose place in its group changed");
    }

    private static Timeline.Look look(Message m) {
        return RowLooks.of(m, true, true, false, null, ZoneOffset.UTC);
    }

    private static Timeline.MessageRow row(List<Timeline.Row> rows, String id) {
        return rows.stream().filter(r -> r instanceof Timeline.MessageRow mr && mr.message().id().equals(id))
                .map(r -> (Timeline.MessageRow) r).findFirst().orElseThrow();
    }

    /** Whose name and picture show is the core's: in a group, someone else's first and last; never in a chat of two. */
    @Test
    void aGroupsRowsSayWhoseNameAndPictureShow() {
        Message a1 = msg("@a", DAY1);
        Message a2 = msg("@a", DAY1.plusSeconds(60));
        List<Message> msgs = List.of(a1, a2);
        ThreadRows.Around group = new ThreadRows.Around(true, id -> ThreadRows.Far.NOT_LOADED, ZoneOffset.UTC, DAY1);
        List<Timeline.Row> rows = new ThreadRows().build(msgs, List.of(), true, group);
        assertTrue(row(rows, a1.id()).look().showSender() && !row(rows, a1.id()).look().avatar(), "the name over the first");
        assertTrue(!row(rows, a2.id()).look().showSender() && row(rows, a2.id()).look().avatar(), "the picture by the last");
        List<Timeline.Row> two = new ThreadRows().build(msgs, List.of(), true, ZoneOffset.UTC, DAY1);
        assertFalse(row(two, a1.id()).look().showSender() || row(two, a2.id()).look().avatarColumn(), "a chat of two shows neither");
    }

    /** A reply's quote: the original loaded, else what the core knows of it far back; its coming redraws the row. */
    @Test
    void aReplyQuotesItsOriginalLoadedOrFarBack() {
        Message original = msg("@a", DAY1);
        original.setBody("la pregunta");
        Message near = msg("@b", DAY1.plusSeconds(60));
        near.setReplyToId(original.id());
        Message far = msg("@b", DAY1.plusSeconds(120));
        far.setReplyToId("$far");
        java.util.Map<String, ThreadRows.Far> known = new java.util.HashMap<>(java.util.Map.of("$far", ThreadRows.Far.LOADING));
        ThreadRows.Around around = new ThreadRows.Around(false, id -> known.getOrDefault(id, ThreadRows.Far.NOT_LOADED), ZoneOffset.UTC, DAY1);
        List<Timeline.Row> rows = new ThreadRows().build(List.of(original, near, far), List.of(), true, around);
        Timeline.Reply loaded = java.util.Objects.requireNonNull(row(rows, near.id()).look().reply());
        assertEquals(Timeline.Quoted.LOADED, loaded.state());
        assertEquals("la pregunta", loaded.text());
        assertNull(row(rows, original.id()).look().reply(), "one that answers nothing quotes nothing");
        Timeline.MessageRow coming = row(rows, far.id());
        assertEquals(Timeline.Quoted.LOADING, java.util.Objects.requireNonNull(coming.look().reply()).state());
        Message fetched = msg("@a", DAY1.minusSeconds(86400));
        fetched.setBody("de hace mucho");
        known.put("$far", new ThreadRows.Far(Timeline.Quoted.FETCHED, fetched));
        Timeline.MessageRow came = row(new ThreadRows().build(List.of(original, near, far), List.of(), true, around), far.id());
        assertEquals("de hace mucho", java.util.Objects.requireNonNull(came.look().reply()).text());
        assertNotEquals(coming, came, "the original coming draws the row again");
    }

    private static Timeline.Content content(List<Timeline.Row> rows, String id) {
        return rows.stream().filter(r -> r instanceof Timeline.MessageRow mr && mr.message().id().equals(id))
                .map(r -> ((Timeline.MessageRow) r).content()).findFirst().orElseThrow();
    }

    @Test
    void eachMessageIsReadOnceWhileItStaysTheSame() {
        Message a = msg("@a", DAY1);
        a.setBody("hola");
        a.setHtml("<b>hola</b> <a href=\"https://a.example/\">ver</a>");
        Message b = msg("@b", DAY1.plusSeconds(60));
        b.setBody("chao");
        ThreadRows threadRows = new ThreadRows();
        List<Timeline.Row> first = threadRows.build(List.of(a, b), List.of(), true, ZoneOffset.UTC, DAY1);
        List<Timeline.Row> again = threadRows.build(List.of(a, b), List.of(), true, ZoneOffset.UTC, DAY1);
        assertSame(content(first, a.id()), content(again, a.id()), "its HTML read once, not at each change of the chat");
        assertSame(content(first, b.id()), content(again, b.id()));
        a.setHtml("<i>hola</i>");
        List<Timeline.Row> edited = threadRows.build(List.of(a, b), List.of(), true, ZoneOffset.UTC, DAY1);
        assertNotSame(content(first, a.id()), content(edited, a.id()), "changed, read again");
        assertEquals(List.of(), content(edited, a.id()).links(), "as it is now");
    }

    @Test
    void whatGoesUnderAMessageIsTheCoresToSay() {
        Message link = msg("@a", DAY1);
        link.setBody("mira https://a.example/v");
        Message alone = msg("@b", DAY1.plusSeconds(600));
        alone.setBody("y https://b.example/ https://c.example/");
        Message embed = msg("@c", DAY1.plusSeconds(1200));
        embed.setBody("https://d.example/v");
        embed.setHtmlText("Un vídeo");
        List<Timeline.Row> rows = new ThreadRows().build(List.of(link, alone, embed), List.of(), true, ZoneOffset.UTC, DAY1);
        assertEquals("https://b.example/", content(rows, alone.id()).card(), "the first link gets its card");
        assertFalse(content(rows, alone.id()).players());
        assertTrue(content(rows, embed.id()).players(), "an embed shows the page: only its video is missing");
        assertNull(content(rows, embed.id()).card());
        // Its bridge sends the video it got as a message of its own, at the same moment, by the same sender.
        Message itsVideo = new Message("$v", "!c", "@a", "@a", false, DAY1);
        itsVideo.setType(MessageType.VIDEO);
        itsVideo.setMediaUrl("mxc://s/v");
        List<Timeline.Row> withMedia = new ThreadRows().build(List.of(link, itsVideo), List.of(), true, ZoneOffset.UTC, DAY1);
        assertTrue(content(withMedia, link.id()).ownMedia(), "its video plays in the next message");
        assertNull(content(withMedia, link.id()).card(), "no card nor player under it");
        assertFalse(content(withMedia, itsVideo.id()).ownMedia(), "the video itself is no one's follower");
    }
}
