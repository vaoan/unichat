package app.unichat.matrix;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A Discord server brought in comes as people write (never every channel at once), and only a server's id is ever sent. */
class DiscordBridgingTest {
    private static final String GUILD = "998877665544332211";

    private FakeDiscordBot bot;

    @BeforeEach
    void fakeHomeserver() throws Exception {
        bot = new FakeDiscordBot();
        bot.answers.add("Successfully bridged guild");
    }

    @AfterEach
    void stop() {
        bot.close();
    }

    @Test
    void aServerAddedComesAsPeopleWriteNeverEveryChannelAtOnce() throws Exception {
        bot.discord.addGroup(GUILD).get();
        assertEquals(1, bot.commands.size(), bot.commands.toString());
        assertTrue(bot.commands.getFirst().endsWith("guilds bridge " + GUILD), bot.commands.toString());
    }

    @Test
    void aServerSwitchedOnInTheListComesTheSameWay() throws Exception {
        bot.discord.setDiscordGuildBridged(GUILD, true).get();
        assertTrue(bot.commands.getFirst().endsWith("guilds bridge " + GUILD), bot.commands.toString());
    }

    @Test
    void whatIsntAServersIdIsRefusedAndNothingIsSent() {
        for (String bad : List.of(GUILD + " --entire", GUILD + "\nlogout", "")) {
            assertThrows(ExecutionException.class, () -> bot.discord.addGroup(bad).get(), bad);
            assertThrows(ExecutionException.class, () -> bot.discord.setDiscordGuildBridged(bad, false).get(), bad);
        }
        assertEquals(List.of(), bot.commands);
    }
}
