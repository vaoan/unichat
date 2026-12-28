package app.unichat.service;

import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.model.PinnedMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chat's pinned messages: kept with what they said, newest pin first, and still there after a restart. */
class PinnedMessagesTest {
    @TempDir Path dir;
    /** Every one made here: each saves in the background, and its folder goes only once each has written. */
    private final List<PinnedMessages> made = new ArrayList<>();

    @AfterEach
    void written() {
        made.forEach(PinnedMessages::flush);
    }

    private PinnedMessages pins(Path file) {
        PinnedMessages p = new PinnedMessages(file);
        made.add(p);
        return p;
    }

    private static Message message(String id, String body, Instant at) {
        Message m = new Message(id, "!c", "@ana", "Ana", false, at);
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    @Test
    void aPinKeepsWhatTheMessageSaidSoItShowsEvenWhenTheMessageIsntLoaded() throws Exception {
        PinnedMessages pins = pins(dir.resolve("pinned-messages.json"));
        List<String> changed = new ArrayList<>();
        pins.addListener(changed::add);
        Instant longAgo = Instant.parse("2025-01-02T03:04:05Z");
        pins.pin("!c", message("$old", "la dirección es Calle 5 #12", longAgo));
        pins.pin("!c", message("$new", "nos vemos el sábado", Instant.parse("2026-11-01T00:00:00Z")));

        List<PinnedMessage> list = pins.of("!c");
        assertEquals(List.of("$new", "$old"), list.stream().map(PinnedMessage::messageId).toList(), "newest pin first");
        assertEquals("la dirección es Calle 5 #12", list.get(1).preview());
        assertEquals("Ana", list.get(1).sender());
        assertEquals(longAgo, list.get(1).sentAt());
        assertTrue(pins.isPinned("!c", "$old"));
        assertEquals(List.of("!c", "!c"), changed, "each change is told, with its chat");

        pins.flush();
        PinnedMessages again = pins(dir.resolve("pinned-messages.json"));
        assertEquals(List.of("$new", "$old"), again.of("!c").stream().map(PinnedMessage::messageId).toList(), "after a restart");

        again.unpin("!c", "$new");
        assertFalse(again.isPinned("!c", "$new"));
        assertEquals(List.of(), again.of("!other"), "another chat has none");
        again.flush(); // what it writes in the background is done before the folder goes
    }

    @Test
    void anotherComputersPinsTakeTheirPlaceAndTheirChatsAreTold() throws Exception {
        Path file = dir.resolve("pinned-messages.json");
        PinnedMessages pins = pins(file);
        pins.pin("!mine", message("$a", "hola", Instant.now()));
        List<String> changed = new ArrayList<>();
        pins.addListener(changed::add);
        byte[] theirs = "{\"!theirs\":[{\"id\":\"$b\",\"sender\":\"Ana\",\"preview\":\"nos vemos\"}]}"
            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
        pins.adopt(theirs);
        assertEquals(List.of(), pins.of("!mine"));
        assertEquals("nos vemos", pins.of("!theirs").getFirst().preview());
        assertEquals(java.util.Set.of("!mine", "!theirs"), new java.util.HashSet<>(changed), "both chats' bars redraw");
        pins.flush();
        assertEquals(new String(pins.json(), java.nio.charset.StandardCharsets.UTF_8),
            new String(pins(file).json(), java.nio.charset.StandardCharsets.UTF_8), "written through its own writer");

        pins.adopt(new byte[0]);
        assertEquals(List.of(), pins.of("!theirs"), "nothing is no pins");
        pins.adopt("[1, {\"x\": 2}]".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        assertEquals(List.of(), pins.of("!theirs"), "nor is what isn't pins");
        pins.flush();
    }

    @Test
    void pinningTwiceKeepsOneAndALongPreviewIsCut() {
        PinnedMessages pins = pins(dir.resolve("p.json"));
        Message m = message("$a", "x".repeat(1000), Instant.now());
        pins.pin("!c", m);
        pins.pin("!c", m);
        assertEquals(1, pins.of("!c").size());
        assertTrue(pins.of("!c").getFirst().preview().length() <= PinnedMessages.MAX_PREVIEW + 1);
        pins.flush();
    }

    /** A preview is cut between whole characters: a flag at the cut is kept or left out whole, never half a flag. */
    @Test
    void aLongPreviewIsCutBetweenWholeCharacters() {
        PinnedMessages pins = pins(dir.resolve("p.json"));
        pins.pin("!c", message("$a", "x".repeat(PinnedMessages.MAX_PREVIEW - 1) + "\uD83C\uDDE8\uD83C\uDDF4 y más", Instant.now()));
        assertEquals("x".repeat(PinnedMessages.MAX_PREVIEW - 1) + "…", pins.of("!c").getFirst().preview());
        pins.flush();
    }

    @Test
    void aDamagedFileIsNoPinsNotAFailure() throws Exception {
        Path f = java.nio.file.Files.writeString(dir.resolve("p.json"), "{ esto no es json");
        assertEquals(List.of(), pins(f).of("!c"));
    }

    @Test
    void aPinMadeOnAnotherComputerIsKnownByWhenItWasSentAndWhatItSaid() {
        PinnedMessages mac = pins(dir.resolve("mac.json"));
        Instant at = Instant.parse("2026-11-01T10:00:00Z");
        mac.pin("telegram:2", message("$mac", "nos vemos el sábado", at));
        PinnedMessages pc = pins(dir.resolve("pc.json"));
        pc.adopt(mac.json());
        Message there = message("$pc", "nos vemos el sábado", at); // its own server's id
        assertTrue(pc.isPinned("telegram:2", there), "the same message, another id");
        assertFalse(pc.isPinned("telegram:2", message("$pc2", "nos vemos el sábado", at.plusSeconds(1))), "another time: another message");
        assertFalse(pc.isPinned("telegram:2", message("$pc3", "otra cosa", at)), "another text: another message");
        pc.unpin("telegram:2", there);
        assertEquals(List.of(), pc.of("telegram:2"), "unpinned there too");
    }

    @Test
    void pinsKeptUnderTheRoomMoveToTheChatsKeyThatEveryComputerShares() {
        PinnedMessages pins = pins(dir.resolve("p.json"));
        pins.pin("!room:localhost", message("$a", "hola", Instant.parse("2026-11-01T10:00:00Z")));
        app.unichat.model.Chat chat = new app.unichat.model.Chat("!room:localhost");
        chat.setPrefKey("telegram:2");
        assertEquals("telegram:2", pins.keyFor(chat));
        assertEquals(1, pins.of("telegram:2").size(), "moved");
        assertEquals(List.of(), pins.of("!room:localhost"));
        app.unichat.model.Chat plain = new app.unichat.model.Chat("!other:localhost");
        assertEquals("!other:localhost", pins.keyFor(plain), "a chat with no key keeps its room");
        plain.setPrefKey(ChatKeys.of(null, null, "!other:localhost"));
        assertEquals("!other:localhost", pins.keyFor(plain), "nor one with no bridge");
    }
}
