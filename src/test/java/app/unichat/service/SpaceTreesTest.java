package app.unichat.service;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static app.unichat.service.ListedService.chat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/** A session's servers' trees: built once per change of its chats, never handed out stale. */
class SpaceTreesTest {
    private final SpaceTrees trees = new SpaceTrees();
    private final Chat general = chat("!general", Network.DISCORD, "#general", Instant.EPOCH);
    private final Chat server = chat("!srv", Network.DISCORD, "Juegos", Instant.EPOCH);
    private final List<Chat> all = new ArrayList<>(List.of(general, server));

    SpaceTreesTest() {
        server.setSpace(true);
        server.setSpaceChildren(List.of(general.id()));
    }

    private List<SpaceTree.Node> tree() {
        return trees.build(new ArrayList<>(all), Network.DISCORD, null, Map.of());
    }

    @Test
    void theSameChatsUnchangedAreOneBuild() {
        List<SpaceTree.Node> first = tree();
        for (int i = 0; i < 20; i++) assertSame(first, tree(), "a list asked again with nothing changed");
        assertEquals(1, trees.builds());
        assertEquals(SpaceTree.build(all, Network.DISCORD, Map.of()), first, "the tree it builds itself");
    }

    @Test
    void aChatThatChangedIsANewTree() {
        var _ = tree();
        general.setTitle("#general-2");
        assertEquals("#general-2", tree().getFirst().children().getFirst().name());
        general.setTitle("#general-2"); // the same again changes nothing
        var _ = tree();
        assertEquals(2, trees.builds());
    }

    @Test
    void aChatMoreOrLessIsANewTree() {
        var _ = tree();
        Chat random = chat("!random", Network.DISCORD, "#random", Instant.EPOCH);
        all.add(random);
        var _ = tree();
        all.remove(random);
        var _ = tree();
        assertEquals(3, trees.builds());
    }

    @Test
    void namesAndAccountsAreTreesOfTheirOwn() {
        var _ = tree();
        var _ = trees.build(all, Network.DISCORD, null, Map.of("!x", "x"));
        var _ = trees.build(all, Network.DISCORD, "acc", Map.of());
        assertEquals(3, trees.builds());
        var _ = tree();
        var _ = trees.build(all, Network.DISCORD, null, Map.of("!x", "x"));
        assertEquals(3, trees.builds(), "each kept beside the others");
        var _ = trees.build(all, Network.DISCORD, null, Map.of("!x", "x", "!y", "y"));
        assertEquals(4, trees.builds(), "a name learnt is a new tree");
    }
}
