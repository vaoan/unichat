package app.unichat.assist;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The style's past versions as entries another computer takes in: each by its moment, undone or not; no other name becomes a file. */
class StyleHistoryEntriesTest {
    @TempDir Path dir;

    @Test
    void anotherComputersVersionsComeInAndGoAsTheirEntriesSay() throws Exception {
        StyleHistory there = new StyleHistory(dir.resolve("there"), Clock.fixed(Instant.parse("2026-12-29T08:00:00Z"), ZoneOffset.UTC));
        there.replaced("antes");
        there.undone("después");
        Map<String, JsonNode> theirs = there.entries();
        assertEquals(2, theirs.size());

        StyleHistory here = new StyleHistory(dir.resolve("here"), Clock.systemUTC());
        Map<String, @Nullable JsonNode> in = new HashMap<>(theirs);
        assertTrue(here.adopt(in));
        assertEquals(theirs, here.entries(), "the same versions, undone as there");
        assertEquals("antes", app.unichat.Present.of(here.lastLearned()).text(), "and the last undo goes back to the same one");

        Map<String, @Nullable JsonNode> gone = new HashMap<>();
        gone.put(theirs.keySet().iterator().next(), null);
        assertTrue(here.adopt(gone));
        assertEquals(1, here.entries().size(), "one taken away there goes here");
    }

    @Test
    void aNameThatIsntAMomentOfOursNeverBecomesAFile() throws Exception {
        StyleHistory here = new StyleHistory(dir.resolve("here"), Clock.systemUTC());
        Map<String, @Nullable JsonNode> planted = new HashMap<>();
        planted.put("../../evil", JsonNodeFactory.instance.objectNode().put("text", "x"));
        assertFalse(here.adopt(planted));
        assertFalse(Files.exists(dir.resolve("evil")) || Files.exists(dir.resolve("here")), "nothing written");
    }
}
