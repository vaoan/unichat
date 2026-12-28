package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.collections.ObservableList;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class RowUpdatesTest {
    private static final ZoneId ZONE = ZoneId.of("UTC");
    private static final Instant START = Instant.parse("2026-11-06T10:00:00Z");
    private final List<String> changes = new ArrayList<>();

    private static Message message(int i, String who) {
        Message m = new Message("m" + i, "c", who, who, false, START.plusSeconds(i));
        m.setBody("texto " + i);
        return m;
    }

    private ObservableList<Timeline.Row> shown(List<Message> messages) {
        ObservableList<Timeline.Row> rows = FXCollections.observableArrayList(new app.unichat.service.ThreadRows().build(messages, app.unichat.service.PlainRows.around(ZONE, Instant.now())));
        rows.addListener((ListChangeListener<Timeline.Row>) c -> {
            while (c.next()) changes.add(c.getFrom() + "-" + c.getTo() + (c.wasAdded() ? "+" + c.getAddedSize() : "") + (c.wasRemoved() ? "-" + c.getRemovedSize() : ""));
        });
        return rows;
    }

    private static List<Message> three() {
        return new ArrayList<>(List.of(message(1, "a"), message(2, "b"), message(3, "c")));
    }

    @Test
    void aNewMessageOnlyAddsItsRow() {
        List<Message> msgs = three();
        ObservableList<Timeline.Row> rows = shown(msgs);
        msgs.add(message(4, "d"));
        List<Timeline.Row> next = new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now()));
        RowUpdates.update(rows, next);
        assertEquals(next, rows);
        assertEquals(List.of("4-5+1"), changes, "the day row and three messages stay untouched");
    }

    @Test
    void aMessageThatJoinsTheGroupRedrawsThePreviousToo() {
        List<Message> msgs = three();
        ObservableList<Timeline.Row> rows = shown(msgs);
        msgs.add(message(4, "c")); // its corners change: it's no longer the last of its group
        List<Timeline.Row> next = new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now()));
        RowUpdates.update(rows, next);
        assertEquals(next, rows);
        assertFalse(((Timeline.MessageRow) rows.get(3)).last());
        assertEquals(List.of("3-3-1", "3-5+2"), changes);
    }

    @Test
    void aChangedMessageOnlyReplacesItsRow() {
        List<Message> msgs = three();
        ObservableList<Timeline.Row> rows = shown(msgs);
        msgs.get(1).setStatus(MessageStatus.READ);
        msgs.get(1).addReaction("❤️", "@a");
        List<Timeline.Row> next = new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now()));
        RowUpdates.update(rows, next);
        assertEquals(next, rows);
        assertEquals(List.of("2-3+1-1"), changes);
    }

    @Test
    void nothingChangedTouchesNothing() {
        List<Message> msgs = three();
        ObservableList<Timeline.Row> rows = shown(msgs);
        RowUpdates.update(rows, new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())));
        assertEquals(List.of(), changes);
    }

    @Test
    void deletedAndOlderMessagesWork() {
        List<Message> msgs = three();
        ObservableList<Timeline.Row> rows = shown(msgs);
        msgs.remove(1);
        RowUpdates.update(rows, new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())));
        assertEquals(new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())), rows);
        msgs.add(0, new Message("m0", "c", "z", "z", false, START.minusSeconds(60)));
        RowUpdates.update(rows, new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())));
        assertEquals(new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())), rows);
    }

    @Test
    void aReactionsNameArrivingLaterRedrawsTheMessage() {
        Message m = message(1, "a");
        int before = m.revision();
        m.setReactionName("mxc://x/y", ":orclove:");
        assertNotEquals(before, m.revision());
    }

    @Test
    void aRepliedMessageThatChangesRedrawsTheReply() {
        Message original = message(1, "a");
        Message reply = message(2, "b");
        reply.setReplyToId(original.id());
        List<Message> msgs = List.of(original, reply);
        int before = ((Timeline.MessageRow) new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())).get(2)).revision();
        original.setBody("editado");
        assertNotEquals(before, ((Timeline.MessageRow) new app.unichat.service.ThreadRows().build(msgs, app.unichat.service.PlainRows.around(ZONE, Instant.now())).get(2)).revision());
    }
}
