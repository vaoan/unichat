package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A message as each of the person's computers knows it: by when it was sent and a hash of what it said, never its id. */
class SyncedMessageTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant AT = Instant.parse("2026-12-30T10:00:00.123Z");

    private static Message said(String id, Instant at, String text) {
        Message m = new Message(id, "!room", "@friend:x", "Friend", false, at);
        m.setBody(text);
        return m;
    }

    @Test
    void theSameMessageOnAnotherServerIsNamedTheSameAndItsTextNeverTravels() {
        SyncedMessage here = SyncedMessage.of(said("$here", AT, "nos vemos  a las\n5"));
        assertTrue(here.names(said("$there", AT, "nos vemos a las 5")), "another id, the same moment and words");
        assertFalse(here.names(said("$there", AT, "otra cosa")));
        assertFalse(here.names(said("$there", AT.plusMillis(1), "nos vemos a las 5")));
        assertFalse(here.json().toString().contains("nos vemos"), "only its hash");
        assertEquals(here, SyncedMessage.read(here.json()));
    }

    @Test
    void whatTheAccountSaysIsTakenOnlyWhenItNamesAMessage() throws Exception {
        for (String bad : List.of("{}", "{\"at\":1}", "{\"at\":-5,\"said\":\"0123456789abcdef\"}", "{\"at\":1.5,\"said\":\"0123456789abcdef\"}",
                "{\"at\":1,\"said\":\"../../etc/passwd\"}", "{\"at\":1,\"said\":\"0123456789ABCDEF\"}", "{\"at\":\"1\",\"said\":\"0123456789abcdef\"}", "[]")) {
            assertNull(SyncedMessage.read(JSON.readTree(bad)), bad);
        }
        assertNull(SyncedMessage.read(null));
        assertEquals(new SyncedMessage(1, "0123456789abcdef"), SyncedMessage.read(JSON.readTree("{\"at\":1,\"said\":\"0123456789abcdef\"}")));
    }

    @Test
    void itsPlaceHereIsItselfOrTheNewestBeforeItNeverOneAfter() {
        SyncedMessage read = SyncedMessage.of(said("$there", AT, "hola"));
        Message before = said("$1", AT.minusSeconds(5), "antes");
        Message same = said("$2", AT, "hola");
        Message sameMomentOther = said("$3", AT, "otra");
        Message after = said("$4", AT.plusSeconds(5), "después");
        Message system = said("$5", AT.minusSeconds(1), "cambió el nombre");
        system.setType(MessageType.SYSTEM);
        assertEquals(same, read.in(List.of(before, same, sameMomentOther, after)));
        assertEquals(before, read.in(List.of(before, system, sameMomentOther, after)), "never one it can't say was read, nor a system line");
        assertNull(read.in(List.of(after)));
        assertTrue(read.covers(SyncedMessage.of(before)));
        assertTrue(read.covers(SyncedMessage.of(same)));
        assertFalse(read.covers(SyncedMessage.of(sameMomentOther)), "the same moment, other words: not read");
        assertFalse(read.covers(SyncedMessage.of(after)));
    }
}
