package app.unichat.matrix;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A Discord server turned on or off here is kept as the person's choice, with the account it was made on, for their
 * other computers; one made on another computer is made at this bridge once Discord is connected to that account.
 */
class DiscordChoicesTest {
    private static final String GUILD = "998877665544332211";
    private static final Account DISCORD = new Account("discordgo:111111111111111111", Network.DISCORD, "Ana", AccountStatus.CONNECTED, null);

    private static ObjectNode choice(boolean on) {
        return JsonNodeFactory.instance.objectNode().put("on", on).put("account", DISCORD.id());
    }

    @Test
    void aServerSwitchedHereIsKeptAsTheChoiceOfTheAccountSignedIn() throws Exception {
        try (FakeDiscordBot bot = new FakeDiscordBot(() -> List.of(DISCORD))) {
            bot.answers.add("Successfully bridged guild");
            bot.discord.setDiscordGuildBridged(GUILD, true).get();
            assertEquals(Map.of(GUILD, choice(true)), bot.discord.synced().here());
        }
    }

    @Test
    void aServerAddedFromGruposIsKeptTheSameWay() throws Exception {
        try (FakeDiscordBot bot = new FakeDiscordBot(() -> List.of(DISCORD))) {
            bot.answers.add("Successfully bridged guild");
            bot.discord.addGroup(GUILD).get();
            assertEquals(Map.of(GUILD, choice(true)), bot.discord.synced().here());
        }
    }

    @Test
    void aChoiceFromAnotherComputerIsMadeHereOnceDiscordConnects() throws Exception {
        AtomicReference<List<Account>> accounts = new AtomicReference<>(List.of());
        try (FakeDiscordBot bot = new FakeDiscordBot(accounts::get)) {
            bot.answers.add("List of guilds:\\n* Games (`" + GUILD + "`) - never bridge messages"); // escaped: the fake writes it into JSON
            bot.answers.add("Successfully bridged guild");
            Map<String, @Nullable JsonNode> came = new java.util.HashMap<>();
            came.put(GUILD, choice(true));
            assertTrue(bot.discord.synced().adopt(came));
            bot.discord.synced().apply().get();
            assertEquals(List.of(), bot.commands, "Discord isn't connected: nothing asked");
            accounts.set(List.of(DISCORD));
            bot.discord.maybePauseArchivedGuilds(Network.DISCORD, List.of(new BridgeProtocol.Login("111111111111111111", "Ana", "CONNECTED")));
            bot.discord.synced().apply().get(); // after the one connecting started
            assertEquals(2, bot.commands.size(), bot.commands.toString());
            assertTrue(bot.commands.get(0).endsWith("guilds status"), bot.commands.toString());
            assertTrue(bot.commands.get(1).endsWith("guilds bridge " + GUILD), bot.commands.toString());
        }
    }
}
