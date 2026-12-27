package app.unichat.matrix;

import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Discord servers the removals see: each server's space, whether it's archived and its rooms; and a removed one's mark. */
class DiscordServersListTest {
    private static final String GUILD = "554433221100998877";
    private static final String SPACE = "!server:example.org";

    private final PreferencesFile prefs = PreferencesFile.inMemory();
    private FakeDiscordBot bot;

    @BeforeEach
    void fakeHomeserver() throws Exception {
        Settings.get().removeFromSet(DiscordServers.PAUSED_GUILDS_KEY, GUILD);
        bot = new FakeDiscordBot();
        bot.proc.setPreferences(prefs);
    }

    @AfterEach
    void stop() {
        bot.close();
        Settings.get().removeFromSet(DiscordServers.PAUSED_GUILDS_KEY, GUILD);
    }

    private void sync(String... rooms) throws java.io.IOException {
        synchronized (bot.proc) {
            bot.proc.process(MatrixClient.JSON.readTree(RestServer.sync(rooms)), true);
        }
    }

    @Test
    void eachServerWithItsSpaceItsArchiveAndItsRooms() throws Exception {
        sync(RestServer.server(SPACE, GUILD, "!a:example.org", "!b:example.org"),
                RestServer.channel("!a:example.org", "a1"), RestServer.channel("!b:example.org", "b1"), RestServer.dm("!dm:example.org"));
        assertEquals(List.of(new DiscordRemovals.Server(GUILD, SPACE, false, 3)), bot.discord.servers(), "its space and two channels");

        prefs.choose("discord:space:" + GUILD, Flag.ARCHIVED, true);
        sync(RestServer.channel("!c:example.org", "c1"), RestServer.server(SPACE, GUILD, "!a:example.org", "!b:example.org", "!c:example.org"));
        assertEquals(List.of(new DiscordRemovals.Server(GUILD, SPACE, true, 4)), bot.discord.servers(), "counted again once a room came");
    }

    @Test
    void aRemovedServerStaysMarkedPausedUntilItsBroughtAgain() throws Exception {
        Settings.get().addToSet(DiscordServers.PAUSED_GUILDS_KEY, GUILD);
        bot.discord.forgetGuild(GUILD);
        assertTrue(DiscordServers.pausedGuilds().contains(GUILD), "its space, still here a while, sends no pause the bridge would refuse");

        bot.answers.add("Successfully bridged guild");
        bot.discord.addGroup(GUILD).get();
        assertEquals(1, bot.commands.size(), bot.commands.toString());
        assertTrue(bot.commands.getFirst().endsWith("guilds bridge " + GUILD), bot.commands.toString());
        assertFalse(DiscordServers.pausedGuilds().contains(GUILD), "brought again: archived, it's paused anew");
    }
}
