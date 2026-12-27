package app.unichat.matrix;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The session's Discord upkeep asks the bridge nothing before the first sync is in, then checks the servers' modes once. */
class DiscordUpkeepTest {
    private final ExecutorService runner = Executors.newSingleThreadExecutor();
    private FakeDiscordBot bot;
    private DiscordUpkeep upkeep;

    @BeforeEach
    void fakeHomeserver() throws Exception {
        bot = new FakeDiscordBot(() -> List.of(new Account(Network.DISCORD, "me", AccountStatus.CONNECTED, "")));
        bot.answers.add("No guilds found");
        upkeep = new DiscordUpkeep(bot.core, bot.discord, bot.bots, runner);
    }

    @AfterEach
    void stop() {
        upkeep.stop();
        bot.close();
    }

    /** Waits for what the upkeep's thread was given so far. */
    private void drained() throws InterruptedException, ExecutionException {
        runner.submit(() -> { }).get();
    }

    @Test
    void theSessionHasOne() {
        assertSame(bot.discord.upkeep(), bot.discord.upkeep());
    }

    @Test
    void nothingBeforeTheFirstSyncThenTheModesOnce() throws Exception {
        upkeep.tick();
        drained();
        assertEquals(List.of(), bot.commands, "the rooms aren't all here yet");

        bot.core.initialSyncDone = true;
        upkeep.tick();
        upkeep.tick();
        drained();
        assertEquals(1, bot.commands.size(), bot.commands.toString());
        assertTrue(bot.commands.getFirst().endsWith("guilds status"), bot.commands.toString());
    }

    @Test
    void aTickAfterTheSessionEndedSendsNothing() {
        bot.core.initialSyncDone = true;
        upkeep.stop();
        upkeep.tick();
        assertEquals(List.of(), bot.commands);
    }
}
