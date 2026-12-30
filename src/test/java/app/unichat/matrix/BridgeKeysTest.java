package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
