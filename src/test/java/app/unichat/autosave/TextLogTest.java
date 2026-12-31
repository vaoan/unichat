package app.unichat.autosave;

import app.unichat.model.SavedText;

import app.unichat.Present;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.model.MessageType;
import app.unichat.support.PathParts;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TextLogTest {
    private static final String CHAT = "!family:demo";
    private static final Instant SENT = Instant.parse("2026-11-18T14:03:00Z");

    @TempDir
    Path dir;
    private Instant now = Instant.parse("2026-11-18T14:03:05Z");

    private TextLog log() {
        return new TextLog(dir, () -> now);
    }

    private static Message text(String id, String body) {
        Message m = new Message(id, CHAT, "@whatsapp_57300:demo", "Ana", false, SENT);
        m.setType(MessageType.TEXT);
        m.setBody(body);
        return m;
    }

    private SavedText seen(Message m) {
        return Present.of(SavedText.of(m, now));
    }

    @Test
    void aMessageIsWrittenOnceAndEachEditAddsAVersion() throws Exception {
        TextLog log = log();
        assertTrue(log.record(CHAT, List.of(seen(text("$1", "mañana no puedo")))));
        assertFalse(log.record(CHAT, List.of(seen(text("$1", "mañana no puedo")))), "the same again: nothing");
        now = now.plusSeconds(60);
        assertTrue(log.record(CHAT, List.of(seen(text("$1", "mañana sí puedo")))), "edited");
        assertEquals(List.of("mañana no puedo", "mañana sí puedo"), log.versions(CHAT, "$1").stream().map(SavedText::text).toList(),
                "oldest first");
        assertEquals(List.of(), log.versions(CHAT, "$2"), "never kept: no copy");
        assertFalse(log().record(CHAT, List.of(seen(text("$1", "mañana sí puedo")))), "known again after a restart, from the file");
        try (var files = Files.list(dir.resolve(TextLog.HERE))) {
            assertEquals(List.of(TextLog.key(CHAT) + " 2026-11.jsonl"), files.map(PathParts::name).toList(),
                    "this computer's file of the chat for the month");
        }
    }

    @Test
    void whatAnotherComputerKeptCountsTooEachVersionOnce() throws Exception {
        TextLog log = log();
        log.record(CHAT, List.of(seen(text("$1", "hola"))));
        Path other = Files.createDirectories(dir.resolve("0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44"));
        Files.writeString(other.resolve(TextLog.key(CHAT) + " 2026-10.jsonl"),
                Present.of(SavedText.of(text("$0", "lo que la laptop vio"), SENT.minusSeconds(86_400 * 30))).json() + "\n"
                        + Present.of(SavedText.of(text("$1", "hola"), SENT.minusSeconds(5))).json() + "\n"
                        + "{esto no es json\n"
                        + "{\"id\": \"$9\"}\n"
                        + Present.of(SavedText.of(text("$2", "cortado"), SENT)).json().substring(0, 20), StandardCharsets.UTF_8);
        assertEquals(List.of("lo que la laptop vio"), log.versions(CHAT, "$0").stream().map(SavedText::text).toList());
        List<SavedText> hello = log.versions(CHAT, "$1");
        assertEquals(1, hello.size(), "seen by both: once");
        assertEquals(SENT.minusSeconds(5), hello.get(0).seen(), "when it was first seen, wherever");
        assertEquals(List.of("$0", "$1"), log.merged(CHAT).stream().map(SavedText::id).toList(),
                "broken and incomplete lines left out");
    }

    @Test
    void aWriteCutShortDoesntSpoilTheNextOne() throws Exception {
        Path own = Files.createDirectories(dir.resolve(TextLog.HERE));
        Files.writeString(own.resolve(TextLog.key(CHAT) + " 2026-11.jsonl"), "{\"id\":\"$0\",\"te", StandardCharsets.UTF_8); // a full disk
        TextLog log = log();
        assertTrue(log.record(CHAT, List.of(seen(text("$1", "hola")))));
        assertEquals(List.of("hola"), log.versions(CHAT, "$1").stream().map(SavedText::text).toList(), "on a line of its own");
    }

    @Test
    void onlyWhatWasSaidIsKept() {
        Message deleted = text("$1", "");
        deleted.markDeleted();
        assertNull(SavedText.of(deleted, SENT));
        assertNull(SavedText.of(text("$2", "   "), SENT), "nothing said");
        Message photo = text("$3", "IMG_1.jpg");
        photo.setType(MessageType.IMAGE);
        assertNull(SavedText.of(photo, SENT), "media is auto-save's other kinds");
        Message sending = text("local:uc1", "va saliendo");
        sending.setStatus(MessageStatus.SENDING);
        assertNull(SavedText.of(sending, SENT), "its id isn't the one it will have");
        Message emote = text("$4", "saluda");
        emote.setType(MessageType.EMOTE);
        assertEquals("saluda", Present.of(SavedText.of(emote, SENT)).text());
    }

    @Test
    void theKeyIsTheSameOnEveryServerAndSaysNothingOfTheChat() {
        String key = TextLog.key("discord:123");
        assertEquals(key, TextLog.key("discord:123"));
        assertTrue(key.matches("[0-9a-f]{12}"), key);
        assertFalse(key.contains("discord") || key.contains("123"), key);
        assertNotEquals(TextLog.key("discord:124"), key);
    }

    private static final String PORTABLE = "discord:123";

    /** Writes {@code lines} as {@code chatId}'s file of {@code month} in {@code folder}. */
    private Path file(String folder, String chatId, String month, String... lines) throws IOException {
        Path f = Files.createDirectories(dir.resolve(folder)).resolve(TextLog.key(chatId) + " " + month + ".jsonl");
        Files.writeString(f, String.join("\n", lines) + "\n", StandardCharsets.UTF_8);
        return f;
    }

    private String line(String id, String body) {
        return seen(text(id, body)).json();
    }

    private List<String> filesHere() throws IOException {
        try (var files = Files.list(dir.resolve(TextLog.HERE))) {
            return files.map(PathParts::name).sorted().toList();
        }
    }

    @Test
    void filesUnderTheRoomsKeyMoveToThePortableOne() throws Exception {
        file(TextLog.HERE, CHAT, "2026-10", line("$1", "octubre"));
        file(TextLog.HERE, CHAT, "2026-11", line("$2", "noviembre"), line("$3", "más"));
        TextLog log = log();
        assertFalse(log.record(PORTABLE, List.of()), "what it wrote under the portable key: read now, none yet");
        assertTrue(log.rekey(CHAT, PORTABLE));
        assertEquals(List.of("$1", "$2", "$3"), log.merged(PORTABLE).stream().map(SavedText::id).toList());
        assertEquals(List.of(TextLog.key(PORTABLE) + " 2026-10.jsonl", TextLog.key(PORTABLE) + " 2026-11.jsonl"), filesHere(),
                "nothing left under the room's key");
        assertFalse(log.record(PORTABLE, List.of(seen(text("$2", "noviembre")))), "what was moved is known as written");
    }

    @Test
    void aMoveIntoAMonthAlreadyThereAppendsAndLosesNothing() throws Exception {
        file(TextLog.HERE, CHAT, "2026-11", line("$2", "viejo"), line("$1", "hola"));
        Path there = file(TextLog.HERE, PORTABLE, "2026-11", line("$1", "hola"), line("$3", "nuevo"));
        Files.writeString(there, Files.readString(there).stripTrailing(), StandardCharsets.UTF_8); // a write cut short
        TextLog log = log();
        assertTrue(log.rekey(CHAT, PORTABLE));
        assertEquals(List.of("$1", "$2", "$3"), log.merged(PORTABLE).stream().map(SavedText::id).toList(), "each version once");
        assertEquals(List.of(TextLog.key(PORTABLE) + " 2026-11.jsonl"), filesHere());
    }

    @Test
    void anotherComputersFilesAreNeverMoved() throws Exception {
        file(TextLog.HERE, CHAT, "2026-11", line("$1", "hola"));
        Path theirs = file("0b6a3f3e-0d1c-4c0e-9a51-6f2d7c1e2b44", CHAT, "2026-11", line("$2", "de la laptop"));
        byte[] before = Files.readAllBytes(theirs);
        assertTrue(log().rekey(CHAT, PORTABLE));
        assertTrue(Files.exists(theirs));
        assertEquals(new String(before, StandardCharsets.UTF_8), Files.readString(theirs, StandardCharsets.UTF_8), "byte for byte");
    }

    @Test
    void aSecondMoveDoesNothing() throws Exception {
        file(TextLog.HERE, CHAT, "2026-11", line("$1", "hola"));
        TextLog log = log();
        assertTrue(log.rekey(CHAT, PORTABLE));
        Path moved = dir.resolve(TextLog.HERE).resolve(TextLog.key(PORTABLE) + " 2026-11.jsonl");
        String before = Files.readString(moved, StandardCharsets.UTF_8);
        assertFalse(log.rekey(CHAT, PORTABLE));
        assertFalse(log().rekey(CHAT, PORTABLE), "after a restart too");
        assertEquals(before, Files.readString(moved, StandardCharsets.UTF_8));
        assertFalse(log.rekey(PORTABLE, PORTABLE), "to itself: nothing");
    }

    @Test
    void aMoveCutShortBeforeItsDeleteIsntAppendedAgain() throws Exception {
        file(TextLog.HERE, CHAT, "2026-11", line("$1", "hola"), line("$2", "viejo"));
        // the last try appended them and couldn't delete the old file: they're in both
        Path there = file(TextLog.HERE, PORTABLE, "2026-11", line("$0", "antes"), line("$1", "hola"), line("$2", "viejo"));
        String before = Files.readString(there, StandardCharsets.UTF_8);
        assertTrue(log().rekey(CHAT, PORTABLE));
        assertEquals(before, Files.readString(there, StandardCharsets.UTF_8), "nothing appended twice");
        assertEquals(List.of(TextLog.key(PORTABLE) + " 2026-11.jsonl"), filesHere());
    }

    @Test
    void aKeyThatChangesAgainMovesItsFilesOnEvenAfterARestart() throws Exception {
        file(TextLog.HERE, CHAT, "2026-10", line("$1", "hola"));
        assertTrue(log().moveTo(CHAT, "whatsapp:573001"));
        assertFalse(log().moveTo(CHAT, "whatsapp:573001"), "the same again: nothing");
        assertTrue(log().moveTo(CHAT, "whatsapp:573001/573009"), "the receiver came later, after a restart");
        assertEquals(List.of(TextLog.key("whatsapp:573001/573009") + " 2026-10.jsonl"), filesHere());
        assertEquals(List.of("$1"), log().merged("whatsapp:573001/573009").stream().map(SavedText::id).toList());
        try (var files = Files.list(dir)) {
            assertEquals(List.of(TextLog.HERE, TextLog.MOVED), files.map(PathParts::name).sorted().toList(),
                    "what was moved where is noted beside the folders, never in one the cloud takes");
        }
    }

    @Test
    void aMovesNoteThatDoesntReadIsTakenAsNone() throws Exception {
        file(TextLog.HERE, CHAT, "2026-10", line("$1", "hola"));
        Files.writeString(dir.resolve(TextLog.MOVED), "{no es json", StandardCharsets.UTF_8);
        assertTrue(log().moveTo(CHAT, PORTABLE), "moved all the same (moves are idempotent)");
        assertEquals(List.of(TextLog.key(PORTABLE) + " 2026-10.jsonl"), filesHere());
        assertFalse(log().moveTo(CHAT, PORTABLE), "and the note written whole again");
    }

    @Test
    void aMovesNoteThatCouldntBeWrittenIsWrittenAtTheNextTry() throws Exception {
        file(TextLog.HERE, CHAT, "2026-10", line("$1", "hola"));
        Path note = Files.createDirectories(dir.resolve(TextLog.MOVED)); // where the note goes can't take a file
        TextLog log = log();
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class, () -> log.moveTo(CHAT, PORTABLE));
        Files.delete(note);
        log.moveTo(CHAT, PORTABLE);
        assertTrue(Files.isRegularFile(note), "never taken as noted while it wasn't: written now");
    }

    @Test
    void chatsWithNothingHereListTheFolderOnceAndWriteNothing() throws Exception {
        file(TextLog.HERE, "!otro:demo", "2026-11", line("$1", "hola"));
        TextLog log = log();
        for (int i = 0; i < 200; i++) {
            assertFalse(log.holds("!r" + i + ":demo"), "nothing of chat " + i);
            assertFalse(log.record("discordgo:" + i, List.of()), "nothing to keep");
        }
        assertTrue(log.holds("!otro:demo"), "what's there is found");
        assertEquals(1, log.listings(), "this computer's folder listed once for every chat, not once each");
        try (var files = Files.list(dir)) {
            assertEquals(List.of(TextLog.HERE), files.map(PathParts::name).toList(), "nothing written for chats with nothing");
        }
    }

    @Test
    void eachChatsFirstKeyIsOneLineOfTheNoteNeverTheNoteRewritten() throws Exception {
        TextLog log = log();
        for (int i = 0; i < 200; i++) assertFalse(log.moveTo("!r" + i + ":demo", "discordgo:" + i), "nothing to move");
        assertEquals(200, Files.readAllLines(dir.resolve(TextLog.MOVED), StandardCharsets.UTF_8).size(), "a line each");
        assertTrue(log.record("discordgo:7", List.of(seen(text("$1", "hola")))));
        assertTrue(log().holds("!r7:demo"), "after a restart its files are known as the chat's");
        assertTrue(log().moveTo("!r7:demo", "discordgo:7/8"), "and move on when its key changes");
        assertEquals(List.of(TextLog.key("discordgo:7/8") + " 2026-11.jsonl"), filesHere());
    }

    @Test
    void theNoteAsWrittenBeforeIsReadAndKeptOn() throws Exception {
        file(TextLog.HERE, "whatsapp:573001", "2026-10", line("$1", "hola"));
        Files.writeString(dir.resolve(TextLog.MOVED_BEFORE), "{\"" + CHAT + "\":\"whatsapp:573001\"}", StandardCharsets.UTF_8);
        assertTrue(log().holds(CHAT), "where they went, as an earlier Unichat noted it");
        assertTrue(log().moveTo(CHAT, "whatsapp:573001/573009"), "moved on from there");
        assertFalse(log().moveTo(CHAT, "whatsapp:573001/573009"), "and the new place noted over the old note");
        assertEquals(List.of(TextLog.key("whatsapp:573001/573009") + " 2026-10.jsonl"), filesHere());
    }
}
