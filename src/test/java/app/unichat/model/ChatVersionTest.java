package app.unichat.model;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A chat counts the changes of what it shows, and only those: the sync tells windows by it. */
class ChatVersionTest {
    @Test
    void theSameValueAgainIsNoChange() {
        Chat c = new Chat("!a");
        c.setTitle("Ana");
        c.setUnreadCount(2);
        c.setMembers(List.of(new Member("@ana", "Ana", null)));
        c.setFeatures(RoomFeatures.discord());
        long v = c.version();
        c.setTitle("Ana");
        c.setUnreadCount(2);
        c.setMembers(List.of(new Member("@ana", "Ana", null)));
        c.setFeatures(RoomFeatures.discord());
        c.setTyping(Set.of());
        c.setLastActivity(null);
        c.setPrefKey("discord:1"); // an identity, not something shown
        assertEquals(v, c.version());
    }

    @Test
    void eachChangeShownCounts() {
        Chat c = new Chat("!a");
        long v = c.version();
        c.setTitle("Ana");
        c.setMuted(true);
        c.setLastActivity(Instant.parse("2026-12-01T00:00:00Z"));
        assertEquals(v + 3, c.version());
        LinkedHashSet<String> two = new LinkedHashSet<>(List.of("Ana", "Beto"));
        c.setTyping(two);
        long typing = c.version();
        c.setTyping(new LinkedHashSet<>(List.of("Beto", "Ana")));
        assertNotEquals(typing, c.version(), "who types is said in order");
    }

    @Test
    void anEqualListGivenAgainKeepsTheOneItHas() {
        Chat c = new Chat("!a");
        c.setMembers(List.of(new Member("@ana", "Ana", null)));
        List<Member> had = c.members();
        c.setMembers(List.of(new Member("@ana", "Ana", null)));
        assertSame(had, c.members());
    }

    @Test
    void discordsFeaturesAreOneForAllItsRooms() {
        assertSame(RoomFeatures.discord(), RoomFeatures.discord(), "every sync made each room's again");
    }
}
