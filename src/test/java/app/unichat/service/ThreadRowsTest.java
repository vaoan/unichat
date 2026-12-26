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
        List<Timeline.Row> rows = ThreadRows.build(List.of(a1, a2, b1, a3), ZoneOffset.UTC);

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
        List<Timeline.Row> rows = ThreadRows.build(List.of(a1, a2, sys), ZoneOffset.UTC);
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
        assertEquals(ThreadRows.build(messages, ZoneOffset.UTC), ThreadRows.build(messages, kept, true, ZoneOffset.UTC),
                "while the chat has older history here, nothing kept shows: it would be shown twice");
        List<Timeline.Row> rows = ThreadRows.build(messages, kept, false, ZoneOffset.UTC);
        assertEquals(new Timeline.KeptHeaderRow(3, "pc"), rows.get(0), "the header first, saying where they came from");
        assertEquals(new Timeline.KeptRow(kept.get(0), true, false), rows.get(1));
        assertEquals(new Timeline.KeptRow(kept.get(1), false, true), rows.get(2), "grouped by sender, as messages are");
        assertEquals(new Timeline.KeptRow(kept.get(2), true, true), rows.get(3));
        assertInstanceOf(Timeline.DayRow.class, rows.get(4), "then the chat's own first day");
        assertEquals(ThreadRows.build(messages, ZoneOffset.UTC), rows.subList(4, rows.size()), "the chat's rows as they were");
    }

    @Test
    void theHeaderNamesAComputerOnlyWhenAllCameFromIt() {
        Instant old = DAY1.minusSeconds(86400);
        assertEquals(new Timeline.KeptHeaderRow(2, null), ThreadRows.build(List.of(),
                List.of(kept("$1", "@a", old, "pc"), kept("$2", "@a", old, "otro")), false, ZoneOffset.UTC).getFirst());
        assertEquals(new Timeline.KeptHeaderRow(1, null), ThreadRows.build(List.of(),
                List.of(new app.unichat.model.KeptLine(kept("$1", "@a", old, "pc").text(), null)), false, ZoneOffset.UTC).getFirst(),
                "this computer's own");
        assertEquals(List.of(), ThreadRows.build(List.of(), List.of(), false, ZoneOffset.UTC), "nothing kept: no header");
    }

    @Test
    void keptRowsAreNeverMessageRows() {
        List<Message> messages = List.of(msg("@a", DAY1), msg("@b", DAY1.plusSeconds(60)));
        List<app.unichat.model.KeptLine> kept = List.of(kept("$1", "@a", DAY1.minusSeconds(600), "pc"),
                kept("$2", "@b", DAY1.minusSeconds(300), "pc"));
        List<Timeline.Row> rows = ThreadRows.build(messages, kept, false, ZoneOffset.UTC);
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
        var a = new Timeline.MessageRow(here, true, true, here.revision(), MessageContents.of(here));
        var b = new Timeline.MessageRow(copy, true, true, copy.revision(), MessageContents.of(copy));
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        copy.setBody("chao");
        assertNotEquals(a, new Timeline.MessageRow(copy, true, true, copy.revision(), MessageContents.of(copy)), "a changed one is drawn again");
        assertNotEquals(a, new Timeline.MessageRow(here, true, false, here.revision(), MessageContents.of(here)), "so is one whose place in its group changed");
    }
}
