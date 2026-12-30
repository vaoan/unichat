package app.unichat.matrix;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A bridged space has a key of its own: an old Discord server's "#general" has the server's id as its channel, and
 * archiving that channel archived the whole server (and, its days later, removed every room of it).
 */
class SpaceKeysTest {
    private static final String ME = "@me:x";
    private static final String GUILD = "111111";
    private static final String SPACE = "!server:x";
    private static final String GENERAL = "!general:x";
    private static final String CHANNEL_KEY = "discordgo:" + GUILD;
    private static final String SPACE_KEY = "discordgo:space:" + GUILD;

    private final PreferencesFile prefs = PreferencesFile.inMemory();
    private final SyncProcessor proc = new SyncProcessor(ME);

    SpaceKeysTest() {
        proc.setPreferences(prefs);
    }

    private static String bridge(String channel) {
        return "{\"type\":\"m.bridge\",\"state_key\":\"b\",\"sender\":\"@discordbot:x\",\"content\":{\"protocol\":{\"id\":\"discordgo\"},"
                + "\"channel\":{\"id\":\"" + channel + "\"}}}";
    }

    private static String spaceCreate() {
        return "{\"type\":\"m.room.create\",\"state_key\":\"\",\"sender\":\"" + ME + "\",\"content\":{\"type\":\"m.space\"}},";
    }

    /** The server's space and, with {@code general}, its "#general" with the server's own id, in one sync. */
    private static JsonNode sync(boolean general) throws IOException {
        String rooms = "\"" + SPACE + "\":{\"state\":{\"events\":[" + spaceCreate() + bridge(GUILD) + "]}}"
                + (general ? ",\"" + GENERAL + "\":{\"state\":{\"events\":[" + bridge(GUILD) + "]}}" : "");
        return MatrixClient.JSON.readTree("{\"rooms\":{\"join\":{" + rooms + "}}}");
    }

    private Chat chat(String id) { return Present.of(proc.room(id)).chat; }

    @Test
    void archivingAnOldServersGeneralLeavesTheServerAsItWas() throws IOException {
        prefs.choose(CHANNEL_KEY, Flag.ARCHIVED, true); // "#general" archived, under the key both had

        proc.process(sync(true), true);

        assertEquals(SPACE_KEY, chat(SPACE).prefKey());
        assertEquals(CHANNEL_KEY, chat(GENERAL).prefKey());
        assertTrue(chat(GENERAL).archived());
        assertFalse(chat(SPACE).archived(), "the channel's choice isn't the server's");
        assertTrue(prefs.current(CHANNEL_KEY).archived(), "and stays the channel's");
    }

    @Test
    void aServerArchivedUnderTheOldKeyKeepsItsChoice() throws IOException {
        prefs.choose(CHANNEL_KEY, Flag.ARCHIVED, true); // no channel with its id: the choice was the server's

        proc.process(sync(false), true);

        assertEquals(SPACE_KEY, chat(SPACE).prefKey());
        assertTrue(chat(SPACE).archived());
        assertFalse(prefs.has(CHANNEL_KEY), "moved, not copied");
    }

    @Test
    void aSpacesChoiceIsKeptUnderItsOwnKey() throws IOException {
        proc.process(sync(true), true);
        prefs.choose(Present.of(chat(SPACE).prefKey()), Flag.ARCHIVED, true);

        proc.process(sync(true), true);

        assertTrue(chat(SPACE).archived());
        assertFalse(chat(GENERAL).archived());
    }

    /**
     * A space kept under its room's key too (by a Unichat that didn't know its bridge) still takes the server's choice
     * kept under the channel's key along: what's moved from the room's key only fills in what that left unsaid.
     */
    @Test
    void aServerArchivedUnderTheOldKeyKeepsItsChoiceWhenItsRoomsKeyHoldsOneToo() throws IOException {
        prefs.choose(CHANNEL_KEY, Flag.ARCHIVED, true);
        prefs.choose("matrix:" + SPACE, Flag.ARCHIVED, false);
        prefs.choose("matrix:" + SPACE, Flag.FAVORITE, true);

        proc.process(sync(false), true);

        assertTrue(chat(SPACE).archived(), "the server's choice under the channel's key");
        assertTrue(chat(SPACE).favorite(), "what only the room's key said");
        assertFalse(prefs.has(CHANNEL_KEY));
        assertFalse(prefs.has("matrix:" + SPACE));
    }
}
