package app.unichat.service;

import app.unichat.Present;
import app.unichat.model.Chat;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mute and archive are each their own: a server carries its channels along in each, one channel never moves its server. */
class SpaceRuleTest {
    @Test
    void mutingAChatLeavesItInTheInbox() throws Exception {
        MockChatService svc = new MockChatService();
        svc.setMuted("!mom:demo", true).get();
        assertTrue(Present.of(svc.chat("!mom:demo")).muted());
        assertFalse(Present.of(svc.chat("!mom:demo")).archived(), "muted, not archived");
        svc.setMuted("!mom:demo", false).get();
        assertFalse(Present.of(svc.chat("!mom:demo")).muted());
    }

    @Test
    void archivingAChatDoesntMuteIt() throws Exception {
        MockChatService svc = new MockChatService();
        svc.setArchived("!mom:demo", true).get();
        assertTrue(Present.of(svc.chat("!mom:demo")).archived());
        assertFalse(Present.of(svc.chat("!mom:demo")).muted(), "archived, not muted");
        svc.setMuted("!mom:demo", true).get();
        svc.setArchived("!mom:demo", false).get();
        assertTrue(Present.of(svc.chat("!mom:demo")).muted(), "unarchiving leaves the mute as it was");
    }

    @Test
    void aServerCarriesItsChannelsAlongInEachButAChannelLeavesItsServer() throws Exception {
        MockChatService svc = new MockChatService();
        svc.setMuted("!srv-memes:demo", true).get();
        assertFalse(Present.of(svc.chat("!server:demo")).muted(), "one muted channel doesn't mute its server");
        svc.setArchived("!srv-memes:demo", true).get();
        assertFalse(Present.of(svc.chat("!server:demo")).archived(), "one archived channel doesn't hide its server");
        svc.setArchived("!srv-memes:demo", false).get();
        svc.setMuted("!srv-memes:demo", false).get();

        svc.setArchived("!server:demo", true).get();
        for (String id : List.of("!server:demo", "!srv-general:demo", "!srv-memes:demo")) {
            assertTrue(Present.of(svc.chat(id)).archived(), id);
            assertFalse(Present.of(svc.chat(id)).muted(), id);
        }
        svc.setMuted("!server:demo", true).get();
        assertTrue(Present.of(svc.chat("!srv-general:demo")).muted());
        svc.setArchived("!server:demo", false).get();
        assertFalse(Present.of(svc.chat("!srv-general:demo")).archived());
        assertTrue(Present.of(svc.chat("!srv-general:demo")).muted(), "the server's mute stays");
    }

    @Test
    void aChannelArrivingInAnArchivedServerIsArchivedToo() throws Exception {
        Chat server = new Chat("!srv");
        Chat category = new Chat("!cat");
        Chat old = new Chat("!old");
        Chat fresh = new Chat("!new");
        Chat elsewhere = new Chat("!dm");
        server.setSpace(true);
        server.setArchived(true);
        server.setSpaceChildren(List.of("!cat"));
        category.setSpace(true);
        category.setArchived(true);
        category.setSpaceChildren(List.of("!old"));
        old.setArchived(true);
        old.setSpaceParents(Set.of("!cat"));
        fresh.setSpaceParents(Set.of("!cat"));
        List<Chat> now = List.of(server, category, old, fresh, elsewhere);
        assertEquals(List.of("!new"), SpaceRule.toInherit(Set.of(), now, Chat::archived), "first sync: whatever is out of line");
        assertEquals(List.of(), SpaceRule.toInherit(Set.of(), now, Chat::muted), "nothing muted: nothing to mute");
        assertEquals(List.of(), SpaceRule.toInherit(Set.of("!srv", "!cat", "!old", "!new", "!dm"), now, Chat::archived),
                "chats already known are left alone (the user may be bringing the server back)");
    }

    @Test
    void aChannelArrivingInAMutedServerIsMutedToo() throws Exception {
        Chat server = new Chat("!srv");
        Chat fresh = new Chat("!new");
        server.setSpace(true);
        server.setMuted(true);
        server.setSpaceChildren(List.of("!new"));
        List<Chat> now = List.of(server, fresh);
        assertEquals(List.of("!new"), SpaceRule.toInherit(Set.of(), now, Chat::muted));
        assertEquals(List.of(), SpaceRule.toInherit(Set.of(), now, Chat::archived), "muted isn't archived");
    }

    /** After every sync, nearly always with nothing new: no chat is even looked at. */
    @Test
    void nothingNewIsNothingToFollowAndNothingLookedAt() {
        Chat server = new Chat("!s");
        server.setSpace(true);
        server.setArchived(true);
        server.setSpaceChildren(List.of("!c"));
        List<Chat> now = List.of(server, new Chat("!c"));
        java.util.concurrent.atomic.AtomicInteger asked = new java.util.concurrent.atomic.AtomicInteger();
        assertEquals(List.of(), SpaceRule.toInherit(Set.of("!s", "!c"), now, c -> asked.incrementAndGet() > 0 && c.archived()));
        assertEquals(0, asked.get());
        assertEquals(List.of("!c"), SpaceRule.toInherit(Set.of("!s"), now, Chat::archived), "a channel that arrived follows");
    }
}
