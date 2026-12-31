package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** A message as each of the person's computers knows it: by when it was sent, never its id nor what it said. */
class SyncedMessageTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant AT = Instant.parse("2026-12-30T10:00:00.123Z");

    private static Message said(String id, Instant at, String text) {
        Message m = new Message(id, "!room", "@friend:x", "Friend", false, at);
        m.setBody(text);
        return m;
    }

    @Test
    void theSameMessageOnAnotherServerIsNamedTheSameEditedOrDeletedAndNothingItSaysTravels() {
        SyncedMessage here = SyncedMessage.of(said("$here", AT, "nos vemos a las 5"));
        Message edited = said("$there", AT, "nos vemos a las 6");
        edited.setEdited(true);
        assertEquals(here, SyncedMessage.of(edited), "edited on one computer only: the same message");
        Message deleted = said("$there", AT, "nos vemos a las 5");
        deleted.markDeleted();
        assertEquals(here, SyncedMessage.of(deleted), "deleted on one only: the same");
        assertNotEquals(here, SyncedMessage.of(said("$there", AT.plusMillis(1), "nos vemos a las 5")));
        assertEquals("{\"at\":" + AT.toEpochMilli() + "}", here.json().toString(), "only when it was sent");
        assertEquals(here, SyncedMessage.read(here.json()));
    }

    @Test
    void whatTheAccountSaysIsTakenOnlyWhenItNamesAMessage() throws Exception {
        for (String bad : List.of("{}", "{\"at\":-5}", "{\"at\":0}", "{\"at\":1.5}", "{\"at\":\"1\"}", "[]")) {
            assertNull(SyncedMessage.read(JSON.readTree(bad)), bad);
        }
        assertNull(SyncedMessage.read(null));
        assertNull(SyncedMessage.read(JSON.readTree("{\"at\":" + Long.MAX_VALUE + "}")), "after every message");
        long tomorrow = app.unichat.support.OtherClocks.latest().plusSeconds(60).toEpochMilli();
        assertNull(SyncedMessage.read(JSON.readTree("{\"at\":" + tomorrow + "}")));
        assertEquals(new SyncedMessage(1), SyncedMessage.read(JSON.readTree("{\"at\":1,\"said\":\"0123456789abcdef\"}")), "the first version's too");
    }

    @Test
    void itsPlaceHereIsItselfOrTheNewestBeforeItNeverOneAfter() {
        SyncedMessage read = SyncedMessage.of(said("$there", AT, "hola"));
        Message before = said("$1", AT.minusSeconds(5), "antes");
        Message same = said("$2", AT, "hola");
        Message sameMoment = said("$3", AT, "otra");
        Message after = said("$4", AT.plusSeconds(5), "después");
        Message system = said("$5", AT.minusSeconds(1), "cambió el nombre");
        system.setType(MessageType.SYSTEM);
        assertEquals(same, read.in(List.of(before, same, sameMoment, after)), "the first sent then");
        Message systemThen = said("$6", AT, "se unió");
        systemThen.setType(MessageType.SYSTEM);
        assertEquals(same, read.in(List.of(before, systemThen, same, after)), "never a system line sent then");
        assertEquals(before, read.in(List.of(before, system, after)), "never one after it, nor a system line");
        assertNull(read.in(List.of(after)));
        assertEquals(SyncedMessage.of(after), read.later(SyncedMessage.of(after)));
        assertEquals(read, read.later(SyncedMessage.of(before)));
        assertEquals(read, read.later(SyncedMessage.of(sameMoment)), "the same moment: the same, kept");
    }

    @Test
    void theNewestSomeoneElseSentIsNeverMineNorASystemLine() {
        Message theirs = said("$1", AT, "hola");
        Message mine = new Message("$2", "!room", "@me:x", "Yo", true, AT.plusSeconds(1));
        Message system = said("$3", AT.plusSeconds(2), "cambió el nombre");
        system.setType(MessageType.SYSTEM);
        assertEquals(theirs, SyncedMessage.newestIncoming(List.of(theirs, mine, system)));
        assertNull(SyncedMessage.newestIncoming(List.of(mine)));
    }

    @Test
    void aPhotoIsTheSameMessageWhateverLanguageEachComputerShowsItIn() {
        Message photo = said("$p", AT, "playa.jpg");
        photo.setType(MessageType.IMAGE);
        String was = app.unichat.support.I18n.locale().toLanguageTag();
        try {
            app.unichat.support.I18n.use("es");
            SyncedMessage spanish = SyncedMessage.of(photo);
            app.unichat.support.I18n.use("en");
            assertEquals(spanish, SyncedMessage.of(photo), "its line says «Foto» on one and «Photo» on the other");
        } finally {
            app.unichat.support.I18n.use(was);
        }
    }
}
