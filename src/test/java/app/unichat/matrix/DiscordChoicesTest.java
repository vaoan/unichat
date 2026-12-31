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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A Discord server turned on or off here is kept as the person's choice, with the account it was made on, for their
 * other computers; one made on another computer is made at this bridge once Discord is connected to that account.
 */
class DiscordChoicesTest {
    private static final String GUILD = "998877665544332211";
    private static final Account DISCORD = new Account(Network.DISCORD.protocolId() + ":111111111111111111", Network.DISCORD, "Ana",
            AccountStatus.CONNECTED, null);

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

    /** A reply that isn't the list (Discord not logged in yet, another command's late answer) leaves the choice for the next try. */
    @Test
    void aReplyThatIsntTheListLeavesTheChoiceForTheNextTry() throws Exception {
        try (FakeDiscordBot bot = new FakeDiscordBot(() -> List.of(DISCORD))) {
            bot.answers.add("You are not logged in"); // the fake writes it into JSON quoted with apostrophes: none in it
            bot.answers.add("List of guilds:\\n* Games (`" + GUILD + "`) - never bridge messages");
            bot.answers.add("Successfully bridged guild");
            Map<String, @Nullable JsonNode> came = new java.util.HashMap<>();
            came.put(GUILD, choice(true));
            assertTrue(bot.discord.synced().adopt(came));
            bot.discord.synced().apply().get(); // after the one adopting started
            bot.discord.synced().apply().get();
            assertTrue(bot.commands.getLast().endsWith("guilds bridge " + GUILD), bot.commands.toString());
        }
    }

    /** A bridge that names no login (the bot chat's one account) can't say whose choice it is: nothing is kept. */
    @Test
    void aChoiceIsKeptOnlyWithTheAccountsOwnId() throws Exception {
        Account botChat = new Account(Network.DISCORD, "Discord", AccountStatus.CONNECTED, null);
        try (FakeDiscordBot bot = new FakeDiscordBot(() -> List.of(botChat))) {
            bot.answers.add("Successfully bridged guild");
            bot.discord.setDiscordGuildBridged(GUILD, true).get();
            assertEquals(Map.of(), bot.discord.synced().here());
        }
    }

    /** Only the bot saying nothing in time is "no answer" (tried again next session); a refusal is an answer, settled. */
    @Test
    void onlyTheBotSayingNothingInTimeIsNoAnswer() {
        assertTrue(DiscordServers.noAnswer(new java.util.concurrent.CompletionException(new MatrixException(0, BotChat.NO_REPLY, "no reply"))));
        assertTrue(DiscordServers.noAnswer(new MatrixException(0, BotChat.NO_REPLY, "no reply")));
        assertFalse(DiscordServers.noAnswer(new java.util.concurrent.CompletionException(new MatrixException(0, null, "Error bridging guild"))));
        assertFalse(DiscordServers.noAnswer(new IllegalStateException("x")));
    }

    /** A refusal of a choice from elsewhere is an answer (settled), and says so in the log; no answer is neither. */
    @Test
    void aRefusalIsSettledAndLogged() {
        java.io.PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        java.io.ByteArrayOutputStream log = new java.io.ByteArrayOutputStream();
        try (java.io.PrintStream caught = new java.io.PrintStream(log, true, java.nio.charset.StandardCharsets.UTF_8)) {
            System.setErr(caught);
            assertTrue(DiscordServers.answered(null));
            assertFalse(DiscordServers.answered(new MatrixException(0, BotChat.NO_REPLY, "no reply")));
            assertTrue(log.toString(java.nio.charset.StandardCharsets.UTF_8).isEmpty(), "nothing said of done nor of no answer");
            assertTrue(DiscordServers.answered(new java.util.concurrent.CompletionException(new MatrixException(0, null, "Failed to bridge"))));
        } finally {
            System.setErr(err);
        }
        assertTrue(log.toString(java.nio.charset.StandardCharsets.UTF_8).contains("refused by this bridge"), log.toString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
