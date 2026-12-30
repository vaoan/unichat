package app.unichat.cloud;

import app.unichat.Present;
import app.unichat.cloud.SyncedPart.Action;
import app.unichat.settings.Settings;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.TextNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two computers on one account, each part merged per entry: a change on one is never undone by an unrelated change on
 * the other, a removal sticks, the later of two changes to one entry wins, a change before a session's first round
 * counts, and they end the same whatever order the entries arrive in.
 */
class EntriesPartTest {
    private static final String PATH = "Unichat/Settings/prueba.json";
    private static final Instant T = Instant.parse("2026-12-29T08:00:00Z");

    @TempDir Path dir;

    /** One computer: what it holds, in memory, and the part over it (its file of entries in its own folder). */
    private final class Computer {
        final String name;
        final java.util.SortedMap<String, String> held = new TreeMap<>();
        /** Keys it can't tell of: missing here, never a removal. */
        final Set<String> unknown = new java.util.HashSet<>();
        EntriesPart part;
        int adopted;
        /** What the person does here while a round takes something in (between its reading and its writing). */
        Runnable whileAdopting = () -> { };
        /** How many keys it keeps of what it holds (a list with a cap of its own, the recents' 60). */
        int cap = Integer.MAX_VALUE;

        Computer(String name) {
            this.name = name;
            part = part();
        }

        EntriesPart part() {
            return new EntriesPart(PATH, "test-" + name, dir.resolve(name), List.of(new EntryFamily("t", () -> {
                Map<String, JsonNode> out = new TreeMap<>();
                held.forEach((k, v) -> out.put(k, TextNode.valueOf(v)));
                return out;
            }, k -> !unknown.contains(k), changes -> {
                adopted++;
                changes.forEach((k, v) -> {
                    if (v == null) held.remove(k);
                    else held.put(k, v.asText());
                });
                while (held.size() > cap) held.remove(held.lastKey());
                whileAdopting.run();
                return true;
            })), new EntriesPart.Before(now -> Bundle.of(name, now, held, null), b -> {
                Map<String, JsonNode> out = new TreeMap<>();
                b.settings().forEach((k, v) -> out.put(Stamps.key("t", k), TextNode.valueOf(v)));
                return out;
            }, live -> {
                Map<String, String> whole = new TreeMap<>();
                Stamps.own(live, "t").forEach((k, v) -> whole.put(k, v.asText()));
                return Bundle.of(name, T, whole, null);
            }));
        }

        Action sync(WebDav dav, long second) throws java.io.IOException {
            return part.sync(dav, T.plusSeconds(second));
        }
    }

    @Test
    void aChangeMadeHereWhileARoundTakesSomethingInIsNeverUndone() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("draft", "hel");
            a.sync(dav, 1);
            b.sync(dav, 2);
            b.held.put("theme", "dark");
            b.sync(dav, 3);
            a.whileAdopting = () -> a.held.put("draft", "hello"); // typed while the round brought the theme
            a.sync(dav, 4);
            a.whileAdopting = () -> { };
            a.sync(dav, 5);
            b.sync(dav, 6);
            assertEquals("hello", a.held.get("draft"), "never put back as it was");
            assertEquals("hello", b.held.get("draft"));
        }
    }

    @Test
    void aFamilyThatKeepsOnlySomeOfWhatCameStopsTakingItInAndEveryComputerAgrees() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.cap = 2;
            b.cap = 2;
            a.held.put("1", "x");
            a.held.put("2", "x");
            b.held.put("0", "y");
            b.held.put("3", "y");
            for (int i = 1; i <= 4; i++) {
                a.sync(dav, 2L * i);
                b.sync(dav, 2L * i + 1);
            }
            int took = a.adopted + b.adopted;
            assertEquals(Action.NOTHING, a.sync(dav, 20), "what its cap left out isn't taken in again and again");
            assertEquals(Action.NOTHING, b.sync(dav, 21));
            assertEquals(took, a.adopted + b.adopted);
            assertEquals(a.held, b.held, "the same on both");
            assertEquals(2, a.held.size());
        }
    }

    @AfterEach
    void forget() {
        for (String c : new String[] {"a", "b", "c"}) Settings.get().set("cloud.base.test-" + c, null);
    }

    @Test
    void aChangeOnOneComputerIsNeverUndoneByAnUnrelatedChangeOnTheOther() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("ui.theme", "DARK");
            a.sync(dav, 0);
            b.sync(dav, 1);
            assertEquals("DARK", b.held.get("ui.theme"), "the first computer's reaches the second");
            a.held.put("ui.accent", "#FF0000"); // changed on both before either sends: different entries
            b.held.put("ui.lang", "es");
            a.sync(dav, 10);
            b.sync(dav, 20); // b's whole file is newer, but a's entry isn't b's to undo
            a.sync(dav, 30);
            Map<String, String> both = Map.of("ui.theme", "DARK", "ui.accent", "#FF0000", "ui.lang", "es");
            assertEquals(both, a.held);
            assertEquals(both, b.held);
        }
    }

    @Test
    void theLaterOfTwoChangesToOneEntryWinsOnBoth() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.sync(dav, 0);
            b.sync(dav, 1);
            a.held.put("ui.theme", "DARK");
            b.held.put("ui.theme", "LIGHT");
            b.sync(dav, 20); // b's change seen later
            a.sync(dav, 10); // a's round is the earlier one: its change loses
            b.sync(dav, 30);
            assertEquals("LIGHT", a.held.get("ui.theme"));
            assertEquals("LIGHT", b.held.get("ui.theme"));
        }
    }

    @Test
    void aRemovalSticksThroughTheOthersUnrelatedChanges() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("folder", "Work");
            a.sync(dav, 0);
            b.sync(dav, 1);
            assertEquals("Work", b.held.get("folder"));
            a.held.remove("folder");
            b.held.put("ui.lang", "es"); // b changes something else, later
            a.sync(dav, 10);
            b.sync(dav, 20);
            a.sync(dav, 30);
            assertFalse(b.held.containsKey("folder"), "the removal reached b");
            assertFalse(a.held.containsKey("folder"), "and b's newer file didn't bring it back to a");
            assertEquals("es", a.held.get("ui.lang"));
            b.held.put("folder", "Home"); // set again after the removal: it stands
            b.sync(dav, 40);
            a.sync(dav, 50);
            assertEquals("Home", a.held.get("folder"));
        }
    }

    @Test
    void whatThisComputerCantTellOfIsNeverARemoval() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("draft", "hola");
            a.sync(dav, 0);
            b.sync(dav, 1);
            b.unknown.add("draft"); // the chat went from b (signed out there): its draft isn't removed
            b.held.remove("draft");
            b.sync(dav, 10);
            a.sync(dav, 20);
            assertEquals("hola", a.held.get("draft"));
        }
    }

    @Test
    void aChangeMadeBeforeASessionsFirstRoundCounts() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("ui.theme", "DARK");
            a.sync(dav, 0);
            b.sync(dav, 1);
            b.held.put("ui.theme", "LIGHT"); // b quits; a changes nothing more
            b.part = b.part(); // Unichat starts again on b, the change already made
            assertEquals(Action.UPLOAD, b.sync(dav, 60), "the first round of the session sends it");
            a.sync(dav, 70);
            assertEquals("LIGHT", a.held.get("ui.theme"));
        }
    }

    @Test
    void onceAgreedNothingGoesToAndFro() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.held.put("ui.theme", "DARK");
            b.held.put("ui.lang", "es");
            a.sync(dav, 0);
            b.sync(dav, 1);
            a.sync(dav, 2);
            int puts = cloud.puts.get();
            int gets = cloud.gets.get();
            for (int i = 10; i < 20; i += 2) {
                assertEquals(Action.NOTHING, a.sync(dav, i));
                assertEquals(Action.NOTHING, b.sync(dav, i + 1));
            }
            assertEquals(puts, cloud.puts.get(), "nothing goes up again");
            assertEquals(gets, cloud.gets.get(), "nor down");
            assertEquals(a.held, b.held);
        }
    }

    @Test
    void aFileOfBeforeIsReadAsItsEntriesSetWhenItWasSaved() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            dav.mkdirs("Unichat/Settings");
            dav.put(PATH, Bundle.of("old", T.plusSeconds(5), Map.of("ui.theme", "DARK"), null).toBytes());
            Computer a = new Computer("a");
            a.held.put("ui.theme", "LIGHT");
            a.held.put("ui.lang", "es");
            Settings.get().set("cloud.base.test-a", Bundle.of("a", T, Map.copyOf(a.held), null).hash()); // as agreed before
            a.sync(dav, 10); // nothing changed here since: older than the file
            assertEquals("DARK", a.held.get("ui.theme"), "the file of before's theme, set when it was saved");
            assertEquals("es", a.held.get("ui.lang"), "and what only this computer has stays");
            JsonNode up = new com.fasterxml.jackson.databind.ObjectMapper().readTree(dav.get(PATH));
            assertEquals(EntriesPart.FORMAT, up.path("format").asInt(), "the merge went up in the new kind");
            assertEquals(Cloud.machine(), Present.of(Bundle.parse(dav.get(PATH))).machine(), "who wrote it still reads");
        }
    }

    @Test
    void aComputerThatChangedSinceItsBaseOfBeforeSendsItsOwnAsNew() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            dav.mkdirs("Unichat/Settings");
            dav.put(PATH, Bundle.of("old", T.plusSeconds(5), Map.of("ui.theme", "DARK"), null).toBytes());
            Computer a = new Computer("a");
            Settings.get().set("cloud.base.test-a", Bundle.of("a", T, Map.of("ui.theme", "DARK"), null).hash());
            a.held.put("ui.theme", "LIGHT"); // changed here after agreeing, before this version's first round
            a.sync(dav, 10);
            assertEquals("LIGHT", a.held.get("ui.theme"));
            Computer b = new Computer("b");
            b.sync(dav, 20);
            assertEquals("LIGHT", b.held.get("ui.theme"), "it reaches the other computer");
        }
    }

    @Test
    void theMergeIsTheSameWhateverOrderTheEntriesArriveIn() {
        String k = Stamps.key("t", "x");
        List<Map<String, Stamp>> sides = List.of(
            Map.of(k, new Stamp(TextNode.valueOf("a"), T)),
            Map.of(k, new Stamp(TextNode.valueOf("b"), T)),
            Map.of(k, Stamp.removed(T)),
            Map.of(k, new Stamp(TextNode.valueOf("c"), T.minusSeconds(1))));
        Map<String, Stamp> first = null;
        List<Integer> order = new ArrayList<>(List.of(0, 1, 2, 3));
        for (int round = 0; round < 24; round++) {
            Collections.rotate(order, 1);
            if (round % 4 == 0) Collections.swap(order, 0, round % 3 + 1);
            Map<String, Stamp> m = Map.of();
            for (int i : order) m = Stamps.merge(m, sides.get(i));
            if (first == null) first = m;
            assertEquals(Stamps.hash(first), Stamps.hash(m), "order " + order);
        }
        assertTrue(Present.of(Present.of(first).get(k)).gone(), "a removal at the same moment sticks");
    }

    @Test
    void aComputerOnAUnichatOfBeforeReadsTheMergeAsItsOwnKindAndWhatItWritesIsTakenIn() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            a.held.put("theme", "dark");
            a.held.put("accent", "blue");
            a.sync(dav, 1);
            Bundle old = Present.of(Bundle.parse(cloud.files.get(PATH)));
            assertEquals(a.held, old.settings(), "the merge, as a whole file of before: one of before takes it in, never writes over it");
            Map<String, String> theirs = new TreeMap<>(old.settings());
            theirs.put("accent", "red"); // changed there, and written as it writes
            cloud.put(PATH, Bundle.of("old", T.plusSeconds(2), theirs, null).toBytes());
            assertEquals(Action.ADOPT, a.sync(dav, 3), "taken in: what it wrote is the whole merge, nothing to send back");
            assertEquals("red", a.held.get("accent"));
            assertEquals(a.held, Present.of(Bundle.parse(cloud.files.get(PATH))).settings());
            assertEquals(Action.NOTHING, a.sync(dav, 4), "once both read it alike, nothing goes to and fro");
        }
    }

    @Test
    void anAccountsFileOfTooManyEntriesIsRefusedWhole() {
        com.fasterxml.jackson.databind.node.ObjectNode n = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        for (int i = 0; i <= Stamps.MAX; i++) n.putObject("k" + i).put("at", T.toString()).put("v", 1);
        assertThrows(java.io.IOException.class, () -> Stamps.read(n, null));
    }

    @Test
    void aFileOfTooManyEntriesPutInTheAccountIsReplacedByThisComputersInsteadOfStoppingThePart() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            StringBuilder planted = new StringBuilder("{\"version\":1,\"format\":2,\"entries\":{");
            for (int i = 0; i <= Stamps.MAX; i++) planted.append(i == 0 ? "" : ",").append("\"k").append(i).append("\":{\"at\":\"").append(T).append("\",\"v\":1}");
            cloud.put(PATH, planted.append("}}").toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Computer a = new Computer("a");
            a.held.put("theme", "dark");
            assertEquals(Action.UPLOAD, a.sync(dav, 1), "this computer's goes up in its place");
            assertTrue(Present.of(EntriesPart.entriesOf(Present.of(cloud.files.get(PATH)))).size() < 10);
        }
    }

    @Test
    void anEntryStampedFarAheadOfThisComputersClockIsLeftOutAndOneALittleAheadNeverOutlivesALaterChange() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            a.held.put("theme", "light");
            a.held.put("accent", "blue");
            a.sync(dav, 1);
            var file = (com.fasterxml.jackson.databind.node.ObjectNode) new com.fasterxml.jackson.databind.ObjectMapper().readTree(cloud.files.get(PATH));
            var entries = (com.fasterxml.jackson.databind.node.ObjectNode) file.get("entries");
            entries.putObject(Stamps.key("t", "theme")).put("at", "+100000-01-01T00:00:00Z").put("v", "planted");
            entries.putObject(Stamps.key("t", "accent")).put("at", T.plusSeconds(3600).toString()).put("v", "red"); // a clock an hour ahead
            cloud.put(PATH, new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsBytes(file));
            a.sync(dav, 2);
            assertEquals("light", a.held.get("theme"), "a time no clock gives is never taken");
            assertEquals("red", a.held.get("accent"), "a clock ahead is still the person's other computer");
            a.held.put("accent", "green"); // changed here after it, by this computer's clock still before its time
            a.sync(dav, 3);
            a.sync(dav, 4);
            assertEquals("green", a.held.get("accent"), "a change here always comes after what it changes");
        }
    }

    @Test
    void entriesThatArentOnesAreLeftOut() throws Exception {
        var n = new com.fasterxml.jackson.databind.ObjectMapper().readTree("""
            {"a":{"at":"not a time","v":1},"b":{"v":1},"c":{"at":"2026-12-29T08:00:00Z"},"d":5,
             "e":{"at":"2026-12-29T08:00:00Z","gone":true},"f":{"at":"2026-12-29T08:00:00Z","v":"x"}}""");
        Map<String, Stamp> read = Stamps.read(n, null);
        assertEquals(Set.of("e", "f"), read.keySet());
        assertTrue(Present.of(read.get("e")).gone());
        assertTrue(Stamps.parts("not a key").isEmpty());
        assertEquals(List.of("c", "telegram:1", "archived"), Stamps.parts(Stamps.key("c", "telegram:1", "archived")));
    }
}
