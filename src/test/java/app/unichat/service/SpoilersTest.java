package app.unichat.service;

import app.unichat.api.MessageTree.Block;
import app.unichat.api.MessageTree.BlockKind;
import app.unichat.api.MessageTree.Part;
import app.unichat.api.MessageTree.Spoiler;
import app.unichat.api.MessageTree.Style;
import app.unichat.api.MessageTree.Text;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A message's spoilers revealed: what they hide in their place, each known by its place as written ({@link Spoilers}). */
class SpoilersTest {
    private static Text t(String s) { return new Text(s, Style.PLAIN); }

    /** "a [b [c]] d [e]": three spoilers, the second inside the first. */
    private static final List<Part> TREE = List.of(new Block(BlockKind.PARAGRAPH, null, List.of(
            t("a "), new Spoiler("ver", List.of(t("b "), new Spoiler("ver", List.of(t("c"))))), t(" d "),
            new Spoiler("ver", List.of(t("e"))))));

    @Test
    void nothingRevealedIsTheTreeAsGiven() {
        assertEquals(TREE, Spoilers.revealed(TREE, Set.of()));
    }

    @Test
    void aRevealedSpoilerIsWhatItHidesInItsPlace() {
        List<Part> second = ((Block) Spoilers.revealed(TREE, Set.of(2)).getFirst()).parts();
        assertEquals(List.of(t("a "), new Spoiler("ver", List.of(t("b "), new Spoiler("ver", List.of(t("c"))))), t(" d "), t("e")), second);
        List<Part> outer = ((Block) Spoilers.revealed(TREE, Set.of(0)).getFirst()).parts();
        assertEquals(List.of(t("a "), t("b "), new Spoiler("ver", List.of(t("c"))), t(" d "), new Spoiler("ver", List.of(t("e")))), outer,
                "the one inside it still veiled");
    }

    @Test
    void theWindowsVeilsAreCountedAsItIsGivenThem() {
        assertEquals(0, Spoilers.at(TREE, Set.of(), 0));
        assertEquals(2, Spoilers.at(TREE, Set.of(), 1), "the one inside a veil isn't given");
        assertEquals(-1, Spoilers.at(TREE, Set.of(), 2));
        assertEquals(1, Spoilers.at(TREE, Set.of(0), 0), "the first revealed: the one it hid is the first veil now");
        assertEquals(2, Spoilers.at(TREE, Set.of(0), 1));
        assertEquals(0, Spoilers.at(TREE, Set.of(2), 0), "revealing one never renumbers another");
    }
}
