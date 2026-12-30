package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each bridge's chats are kept under a key every computer shares ("&lt;protocol&gt;:&lt;channel&gt;"), from its own
 * m.bridge with the protocol id that bridge really sends (its {@code BeeperBridgeType}). Messenger's "facebookgo" and
 * Instagram's "instagramgo" weren't known: their chats were kept under "matrix:&lt;room&gt;", which differs per computer,
 * so archives, mutes and folders never matched on another computer (2026-12-29).
 */
class BridgeKeysTest {
    private static final String ME = "@me:x";
    private static final String ROOM = "!room:x";

    private final PreferencesFile prefs = PreferencesFile.inMemory();
    private final SyncProcessor proc = new SyncProcessor(ME);

    BridgeKeysTest() {
        proc.setPreferences(prefs);
    }

    private static JsonNode sync(String bot, String protocol, String channel) throws IOException {
        String bridge = "{\"type\":\"m.bridge\",\"state_key\":\"b\",\"sender\":\"@" + bot + ":x\",\"content\":{\"protocol\":{\"id\":\""
                + protocol + "\"},\"channel\":{\"id\":\"" + channel + "\"}}}";
        return MatrixClient.JSON.readTree("{\"rooms\":{\"join\":{\"" + ROOM + "\":{\"state\":{\"events\":[" + bridge + "]}}}}}");
    }

    private Chat chat() { return Present.of(proc.room(ROOM)).chat; }

    @ParameterizedTest
    @CsvSource({"facebookbot,facebookgo", "instagrambot,instagramgo", "slackbot,slackgo", "whatsappbot,whatsapp",
        "telegrambot,telegram", "signalbot,signal", "twitterbot,twitter", "linkedinbot,linkedin", "gmessagesbot,gmessages",
        "discordbot,discordgo"})
    void aBridgesChatIsKeptUnderAKeyEveryComputerShares(String bot, String protocol) throws IOException {
        proc.process(sync(bot, protocol, "c42"), true);
        assertEquals(protocol + ":c42", chat().prefKey());
    }

    /** A chat kept under its room's key before takes its choices along to the shared key. */
    @ParameterizedTest
    @CsvSource({"facebookbot,facebookgo", "instagrambot,instagramgo"})
    void aChoiceKeptUnderTheRoomsKeyMovesToTheSharedOne(String bot, String protocol) throws IOException {
        prefs.choose("matrix:" + ROOM, Flag.ARCHIVED, true);
        proc.process(MatrixClient.JSON.readTree("{\"rooms\":{\"join\":{\"" + ROOM + "\":{\"state\":{\"events\":[]}}}}}"), true);
        proc.process(sync(bot, protocol, "c42"), true);
        assertEquals(protocol + ":c42", chat().prefKey());
        assertTrue(chat().archived());
        assertTrue(prefs.current(protocol + ":c42").archived());
    }

    /**
     * Unichat started again (1.5.2 on a file of 1.5.1): the chat's bridge is known from its first sync, so nothing in
     * this run ever kept it under its room's key, and what was chosen under "matrix:&lt;room&gt;" (archived, muted, a
     * folder) was left behind: the chat lost it on the computer where it was set, and the shared key never carried it.
     */
    @ParameterizedTest
    @CsvSource({"facebookbot,facebookgo,true", "instagrambot,instagramgo,true", "slackbot,slackgo,true",
        "facebookbot,facebookgo,false"})
    void whatWasChosenUnderTheRoomsKeyBeforeARestartMovesToTheSharedOne(String bot, String protocol, boolean answered)
            throws IOException {
        String before = "matrix:" + ROOM;
        prefs.choose(before, Flag.ARCHIVED, true);
        prefs.choose(before, Flag.MUTED, true);
        String folder = prefs.createFolder("Friends");
        prefs.setInFolder(folder, before, true);

        proc.process(sync(bot, protocol, "c42"), answered);

        String shared = protocol + ":c42";
        assertEquals(shared, chat().prefKey());
        assertTrue(chat().archived(), "still archived on the computer where it was archived");
        assertTrue(chat().muted());
        assertTrue(prefs.current(shared).archived());
        assertFalse(prefs.has(before), "nothing left under the key no other computer knows");
        assertEquals(List.of(shared), prefs.folders().getFirst().chatKeys());
        PreferencesFile elsewhere = PreferencesFile.inMemory();
        assertTrue(elsewhere.replace(prefs.json()));
        assertTrue(elsewhere.current(shared).archived(), "and it travels under the key every computer shares");
    }

    /** A folder that held the chat by its room's key, with nothing else chosen for it, holds it by the shared key. */
    @ParameterizedTest
    @CsvSource({"facebookbot,facebookgo", "instagrambot,instagramgo"})
    void aFolderHoldingTheRoomsKeyAloneMovesToTheSharedOne(String bot, String protocol) throws IOException {
        String folder = prefs.createFolder("Work");
        prefs.setInFolder(folder, "matrix:" + ROOM, true);
        proc.process(sync(bot, protocol, "c42"), true);
        assertEquals(List.of(protocol + ":c42"), prefs.folders().getFirst().chatKeys());
    }

    /** The room's key showing up again after the chat's key was settled is still moved, not left behind. */
    @Test
    void theRoomsKeyComingBackLaterIsMovedAgain() throws IOException {
        proc.process(sync("facebookbot", "facebookgo", "c42"), true);
        prefs.choose("matrix:" + ROOM, Flag.ARCHIVED, true);
        proc.process(MatrixClient.JSON.readTree("{\"rooms\":{\"join\":{\"" + ROOM + "\":{}}}}"), true);
        assertTrue(chat().archived());
        assertTrue(prefs.current("facebookgo:c42").archived());
        assertFalse(prefs.has("matrix:" + ROOM));
    }
}
