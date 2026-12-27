package app.unichat.matrix;

import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pausing a Discord server the bridge refused isn't forgotten: it's tried again, like a mute rule. */
class DiscordPauseRetryTest {
    private static final String GUILD = "998877665544332211";

    private FakeDiscordBot bot;
    private List<String> commands;
    private List<String> answers;
    private DiscordServers discord;

    @BeforeEach
    void fakeHomeserver() throws Exception {
        Settings.get().removeFromSet(DiscordServers.PAUSED_GUILDS_KEY, GUILD);
        bot = new FakeDiscordBot();
        commands = bot.commands;
        answers = bot.answers;
        discord = bot.discord;
    }

    @AfterEach
    void stop() {
        bot.close();
        Settings.get().removeFromSet(DiscordServers.PAUSED_GUILDS_KEY, GUILD);
    }

    @Test
    void aRefusedPauseIsTriedAgainWhenItsTimeComes() throws Exception {
        answers.addAll(List.of("Failed to get guild", "Set guild bridging mode to nothing"));
        discord.setGuildPaused(GUILD, true);
        assertFalse(DiscordServers.pausedGuilds().contains(GUILD), "the bridge refused it");

        discord.retryGuildPauses(Instant.now()).get();
        assertEquals(1, commands.size(), "not before its time: " + commands);

        discord.retryGuildPauses(Instant.now().plus(Retry.LAST)).get();
        assertEquals(2, commands.size(), commands.toString());
        assertTrue(commands.get(1).contains("guilds bridging-mode " + GUILD + " nothing"), commands.toString());
        assertTrue(DiscordServers.pausedGuilds().contains(GUILD), "paused at last");

        discord.retryGuildPauses(Instant.now().plus(Retry.LAST)).get();
        assertEquals(2, commands.size(), "done is done: " + commands);
    }

    @Test
    void theLatestChoiceIsTheOneTriedAgain() throws Exception {
        answers.addAll(List.of("Failed to get guild", "Failed to get guild", "Set guild bridging mode to create-on-message"));
        discord.setGuildPaused(GUILD, true);
        discord.setGuildPaused(GUILD, false);

        discord.retryGuildPauses(Instant.now().plus(Retry.LAST)).get();
        assertEquals(3, commands.size(), "one retry, not one per choice: " + commands);
        assertTrue(commands.get(2).endsWith("create-on-message"), commands.toString());
        assertFalse(DiscordServers.pausedGuilds().contains(GUILD));
    }

    @Test
    void aPauseForWhatIsntAServersIdIsNeverSent() throws Exception {
        answers.add("Set guild bridging mode to nothing");
        discord.setGuildPaused("998877 everything", true);
        discord.retryGuildPauses(Instant.now().plus(Retry.LAST)).get();
        assertEquals(List.of(), commands);
    }
}
