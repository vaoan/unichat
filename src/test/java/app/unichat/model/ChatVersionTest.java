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
        Set<String> two = new LinkedHashSet<>(List.of("Ana", "Beto"));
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

    /** Every setter of what a chat shows counts its change (an identity, its keys, doesn't): none is left out. */
    @Test
    void everySetterOfWhatIsShownCounts() throws Exception {
        for (java.lang.reflect.Method m : Chat.class.getMethods()) {
            if (!m.getName().startsWith("set") || m.getParameterCount() != 1) continue;
            if (m.getName().equals("setPrefKey") || m.getName().equals("setTextKey")) continue;
            Chat c = new Chat("!a");
            long v = c.version();
            m.invoke(c, value(m, 0));
            m.invoke(c, value(m, 1));
            assertNotEquals(v, c.version(), m.getName() + " counts its change");
        }
    }

    /** Two different values a setter takes ({@code which} 0 or 1). */
    private static Object value(java.lang.reflect.Method m, int which) {
        Class<?> t = m.getParameterTypes()[0];
        if (t == boolean.class) return which == 1;
        if (t == int.class) return 3 + which;
        if (t == String.class) return "v" + which;
        if (t == Instant.class) return Instant.ofEpochSecond(1 + which);
        if (t == Network.class) return which == 0 ? Network.DISCORD : Network.TELEGRAM;
        if (t == RoomFeatures.class) return which == 0 ? RoomFeatures.discord() : RoomFeatures.UNKNOWN;
        if (t == Set.class) return Set.of("v" + which);
        if (t == List.class) {
            boolean members = ((java.lang.reflect.ParameterizedType) m.getGenericParameterTypes()[0]).getActualTypeArguments()[0] == Member.class;
            return members ? List.of(new Member("@m" + which, "M", null)) : List.of("v" + which);
        }
        throw new AssertionError("a setter of a type the test doesn't know: " + m);
    }
}
