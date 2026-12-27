package app.unichat.matrix;

import app.unichat.service.BridgeAccess;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DiscordGuildsTest {
    @Test
    void parsesTheBridgesGuildList() {
        List<BridgeAccess.DiscordGuild> g = BridgeProtocol.parseGuilds("""
                List of guilds:
                * FF14 Housing (`123456789012345678`) - never bridge messages
                * Amigos (con paréntesis) (`223456789012345678`) - bridge all messages and create portals on first message
                * Trabajo (`323456789012345678`) - bridge all messages and create portals proactively
                """);
        assertEquals(3, g.size());
        assertEquals(new BridgeAccess.DiscordGuild("123456789012345678", "FF14 Housing", false), g.get(0));
        assertEquals("Amigos (con paréntesis)", g.get(1).name());
        assertTrue(g.get(1).bridged());
        assertTrue(g.get(2).bridged());
    }

    /** A server's name is a stranger's: one that looks like another server's line never passes for it. */
    @Test
    void aNameThatLooksLikeAnotherServersLineIsOnlyAName() {
        List<BridgeAccess.DiscordGuild> g = BridgeProtocol.parseGuilds(
                "* Evil (`111111111111111111`) - bridge all messages and create portals proactively (`999999999999999999`) - never bridge messages\n");
        assertEquals(1, g.size());
        assertEquals("999999999999999999", g.getFirst().id(), "the id is the line's last");
        assertEquals(java.util.Set.of(), BridgeProtocol.proactiveGuilds(
                "* Evil (`111111111111111111`) - bridge all messages and create portals proactively (`999999999999999999`) - never bridge messages"));
    }

    @Test
    void theServersBringingEverythingAreFound() {
        assertEquals(java.util.Set.of("323456789012345678"), BridgeProtocol.proactiveGuilds("""
                * Amigos (`223456789012345678`) - bridge all messages and create portals on first message
                * Trabajo (`323456789012345678`) - bridge all messages and create portals proactively
                """));
    }

    @Test
    void onlyDigitsAreAServersId() {
        assertTrue(BridgeProtocol.guildId("123456789012345678"));
        for (String bad : new String[] {"", "1".repeat(26), "123456 --entire", "123456\nlogout", "12345a", "٣٣٣٣٣٣"}) {
            assertFalse(BridgeProtocol.guildId(bad), bad);
        }
        assertFalse(BridgeProtocol.guildId(null));
    }

    @Test
    void anUnbridgeIsDoneWhenTheServersRoomsAreGoneOrThereWereNone() {
        assertTrue(BridgeProtocol.unbridged("Successfully unbridged guild"));
        assertTrue(BridgeProtocol.unbridged("Error unbridging guild: guild not found"));
        assertTrue(BridgeProtocol.unbridged("Error unbridging guild: that guild is not bridged"));
        assertFalse(BridgeProtocol.unbridged("Error unbridging guild: only bridge admins can unbridge guilds with other users"));
        assertFalse(BridgeProtocol.unbridged("You're not logged in"));
    }

    @Test
    void noGuilds() {
        assertEquals(0, BridgeProtocol.parseGuilds("No guilds found").size());
    }

    private static final List<BridgeAccess.DiscordGuild> GUILDS = List.of(
            new BridgeAccess.DiscordGuild("1", "Uno", false),
            new BridgeAccess.DiscordGuild("2", "Dos", true),
            new BridgeAccess.DiscordGuild("3", "Tres", false));

    @Test
    void aServerWhoseSpaceAlreadyArrivedIsNoLongerToAdd() {
        assertEquals(List.of("3"), BridgeProtocol.offers(GUILDS, java.util.Set.of("1")).stream()
                .map(app.unichat.service.ChatService.GroupOffer::id).toList());
    }

    @Test
    void aStatusIsItsListOrThatThereIsNone() {
        assertTrue(BridgeProtocol.guildStatus("No guilds found"));
        assertTrue(BridgeProtocol.guildStatus("List of guilds:\n\n* Games (`111111111111111111`) - never bridge messages"));
        assertFalse(BridgeProtocol.guildStatus("You're not logged in"));
        assertFalse(BridgeProtocol.guildStatus("Successfully unbridged guild"));
    }

    @Test
    void aLineStartsOnItsOwnLine() {
        // A name line without its id, then a line that begins with one: never read as one server across the two.
        assertEquals(List.of(), BridgeProtocol.parseGuilds("* Games\n(`111111111111111111`) - never bridge messages"));
    }
}
