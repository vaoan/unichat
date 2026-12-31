package app.unichat.assist;

import app.unichat.api.StyleCorrection;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WritingStyleTest {
    @TempDir Path dir;

    @Test
    void anUnchangedDraftTeachesNothing() {
        WritingStyle s = new WritingStyle(dir);
        s.addCorrection("hola", " hola ");
        assertTrue(s.pending().isEmpty());
    }

    @Test
    void correctionsKeepTheLast20AndSurviveARestart() {
        WritingStyle s = new WritingStyle(dir);
        for (int i = 0; i < 25; i++) s.addCorrection("borrador " + i, "enviado " + i);
        assertEquals(20, s.pending().size());
        assertEquals(new StyleCorrection("borrador 5", "enviado 5"), s.pending().get(0));
        assertEquals(s.pending(), new WritingStyle(dir).pending());
    }

    @Test
    void correctionsKeepTheirContextAndOldOnesWithoutItStillLoad() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("writing-style-corrections.json"), "[{\"draft\":\"jajaja\",\"sent\":\"hahaha\"}]");
        WritingStyle s = new WritingStyle(dir);
        assertEquals(java.util.List.of(new StyleCorrection("jajaja", "hahaha")), s.pending());
        s.addCorrection(new StyleCorrection(" Claro, voy ", "Claro, ya voy", "¿vienes?"));
        assertEquals(new StyleCorrection("Claro, voy", "Claro, ya voy", "¿vienes?"), new WritingStyle(dir).pending().get(1));
    }

    @Test
    void usedCorrectionsLeaveAndForgetEmptiesAll() {
        WritingStyle s = new WritingStyle(dir);
        for (int i = 0; i < 3; i++) s.addCorrection("b" + i, "e" + i);
        s.used(s.pending().subList(0, 2));
        assertEquals(java.util.List.of(new StyleCorrection("b2", "e2")), s.pending());
        s.save("- x");
        assertEquals("- x", new WritingStyle(dir).text());
        s.forget();
        assertEquals("", s.text());
        assertTrue(s.pending().isEmpty());
    }

    /**
     * Corrections once learned from were dropped, leaving only the style's summary: the drafts never saw "you proposed
     * this, I sent that" again. They're kept (the newest 40, this computer's) and given to drafts as examples, the
     * chat's own first.
     */
    @Test
    void correctionsLearnedFromAreKeptAsExamplesTheChatsOwnFirst() {
        WritingStyle s = new WritingStyle(dir);
        s.addCorrection(new StyleCorrection("Dale 👀", "Dale", "¿vamos?", "!ana"));
        s.addCorrection(new StyleCorrection("Sí, me parece bien", "sip", "¿te sirve?", "!beto"));
        s.addCorrection(new StyleCorrection("Claro que sí", "claro", "¿mañana?", "!ana"));
        s.used(s.pending().subList(0, 2)); // learning took the two oldest
        assertEquals(1, s.pending().size());
        java.util.List<StyleCorrection> forAna = new WritingStyle(dir).examples("!ana", 6);
        assertEquals(java.util.List.of("claro", "Dale", "sip"), forAna.stream().map(StyleCorrection::sent).toList(),
                "the chat's own first (newest first), learned or not, then the others");
        assertEquals(2, new WritingStyle(dir).examples("!ana", 2).size(), "a few, not all");
        s.forget();
        assertTrue(new WritingStyle(dir).examples("!ana", 6).isEmpty(), "forgetting forgets them too");
    }

    @Test
    void onlyTheNewestLearnedAreKept() {
        WritingStyle s = new WritingStyle(dir);
        for (int i = 0; i < WritingStyle.MAX_LEARNED + 5; i++) {
            s.addCorrection(new StyleCorrection("borrador " + i, "enviado " + i, null, "!c"));
            s.used(s.pending().subList(0, 1));
        }
        java.util.List<StyleCorrection> all = s.examples("!c", 1000);
        assertEquals(WritingStyle.MAX_LEARNED, all.size());
        assertEquals("enviado " + (WritingStyle.MAX_LEARNED + 4), all.get(0).sent(), "newest first");
    }

    /** What came from the account for {@code key}: the correction as another computer holds it, made {@code at}. */
    private static com.fasterxml.jackson.databind.node.ObjectNode came(StyleCorrection c, long at) {
        return new com.fasterxml.jackson.databind.ObjectMapper().<com.fasterxml.jackson.databind.node.ObjectNode>valueToTree(c).put("at", at);
    }

    @Test
    void aCorrectionFromTheAccountIsTakenOnlyAsOneAndOnlyIfNotLearnedHere() {
        WritingStyle s = new WritingStyle(dir, java.time.Clock.fixed(java.time.Instant.parse("2026-12-30T10:00:00Z"), java.time.ZoneOffset.UTC));
        s.addCorrection("ya", "Ya voy");
        s.used(s.pending().subList(0, 1)); // learned here
        StyleCorrection learnedHere = new StyleCorrection("ya", "Ya voy");
        StyleCorrection huge = new StyleCorrection("a".repeat(Corrections.MAX_TEXT + 1), "b");
        StyleCorrection longChat = new StyleCorrection("c", "d", null, "!".repeat(Corrections.MAX_CHAT_ID + 1));
        StyleCorrection fine = new StyleCorrection("e", "f", "¿y?", "!there");
        java.util.Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> changes = new java.util.HashMap<>();
        changes.put(Corrections.key(learnedHere), came(learnedHere, 1));
        changes.put(Corrections.key(huge), came(huge, 1));
        changes.put(Corrections.key(longChat), came(longChat, 1));
        changes.put("not-its-key", came(fine, 1));
        changes.put(Corrections.key(fine), com.fasterxml.jackson.databind.node.TextNode.valueOf("no correction"));
        assertFalse(s.adoptPending(changes), "learned here already, larger than one is, or not its own key: none taken");
        assertTrue(s.pending().isEmpty());
        assertFalse(s.adoptPending(java.util.Map.of(Corrections.key(fine), came(fine, Long.MAX_VALUE))), "made when no clock says: first for ever");
        assertTrue(s.adoptPending(java.util.Map.of(Corrections.key(fine), came(fine, 1))));
        assertEquals(java.util.List.of(fine), new WritingStyle(dir).pending(), "kept, and its time with it");
        assertEquals(1, app.unichat.Present.of(s.pendingEntries().get(Corrections.key(fine))).get("at").asLong(), "as it came: one changed would travel back");
    }

    @Test
    void everyComputerKeepsTheSameNewestCorrectionsByWhenTheyWereMade() {
        java.time.Instant t = java.time.Instant.parse("2026-12-30T10:00:00Z");
        WritingStyle here = new WritingStyle(dir.resolve("here"), java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        for (int i = 0; i < WritingStyle.MAX_PENDING; i++) here.addCorrection("aquí " + i, "Aquí " + i); // made at t on
        java.util.Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> later = new java.util.HashMap<>();
        for (int i = 0; i < 5; i++) {
            StyleCorrection c = new StyleCorrection("allá " + i, "Allá " + i);
            later.put(Corrections.key(c), came(c, t.plusSeconds(60 + i).toEpochMilli())); // made after, elsewhere
        }
        assertTrue(here.adoptPending(later));
        java.util.List<String> kept = here.pending().stream().map(StyleCorrection::sent).toList();
        assertEquals(WritingStyle.MAX_PENDING, kept.size());
        assertEquals(java.util.List.of("Allá 0", "Allá 1", "Allá 2", "Allá 3", "Allá 4"), kept.subList(kept.size() - 5, kept.size()), "the newest, wherever made");
        assertFalse(kept.contains("Aquí 0"), "this computer's oldest went, as they go on the other");
        assertTrue(kept.contains("Aquí 5"));
    }

    /** Linear, it's done in moments; worked out for each held as well, 16 MiB of them ran past JUnit's limit (hours). */
    @Test
    void anAccountFullOfCorrectionsIsTakenInAtOnce() {
        WritingStyle s = new WritingStyle(dir);
        java.util.Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> many = new java.util.HashMap<>();
        for (int i = 0; i < 60_000; i++) {
            StyleCorrection c = new StyleCorrection("b" + i, "e" + i);
            many.put(Corrections.key(c), came(c, i));
        }
        assertTrue(s.adoptPending(many));
        assertTrue(s.adoptLearned(many));
        assertTrue(s.pending().isEmpty(), "learned elsewhere: none waits here");
        assertEquals(WritingStyle.MAX_LEARNED, s.examples("!x", 1000).size());
    }

    @Test
    void aDamagedFileOfCorrectionsTakesNoneAwayFromTheOtherComputers() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("writing-style-corrections.json"), "[{\"draft\":");
        WritingStyle s = new WritingStyle(dir);
        assertTrue(s.pending().isEmpty());
        assertFalse(s.pendingKnows("any"), "none here is no removal: the file's were lost here only");
        assertTrue(java.nio.file.Files.exists(dir.resolve("writing-style-corrections.json.damaged")), "set aside, not lost");
        StyleCorrection c = new StyleCorrection("a", "b");
        assertTrue(s.adoptPending(java.util.Map.of(Corrections.key(c), came(c, 1))));
        assertTrue(s.pendingKnows("any"), "the account's in: from now on one going here goes everywhere");
    }

    @Test
    void oneTakenAwayHereWhileItsFileWasDamagedGoesEverywhere() throws Exception {
        java.nio.file.Files.writeString(dir.resolve("writing-style-corrections.json"), "[{\"draft\":");
        java.nio.file.Files.writeString(dir.resolve("writing-style-learned.json"), "[{\"draft\":");
        WritingStyle s = new WritingStyle(dir);
        s.addCorrection("a", "b");
        s.addCorrection("c", "d");
        String used = Corrections.key(new StyleCorrection("a", "b"));
        String forgotten = Corrections.key(new StyleCorrection("c", "d"));
        s.used(s.pending().subList(0, 1)); // learned from: no longer pending
        assertTrue(s.pendingKnows(used), "used up here: everywhere");
        assertTrue(s.learnedKnows(used));
        assertFalse(s.pendingKnows("one lost with the file"), "only not known: the account's may come");
        s.forget(); // every one goes
        assertTrue(s.pendingKnows(forgotten), "forgotten here: everywhere, never handed back by the account");
        assertTrue(s.learnedKnows(used));
        assertTrue(s.pendingKnows("one lost with the file"), "every one: those lost with the file too");
        assertTrue(s.learnedKnows("one lost with the file"));
    }

    @Test
    void oneFromALaterUnichatIsKeptAsItCame() {
        WritingStyle s = new WritingStyle(dir);
        StyleCorrection c = new StyleCorrection("a", "b");
        var v = came(c, 1);
        v.put("mood", "warm"); // a field this version doesn't know
        assertTrue(s.adoptPending(java.util.Map.of(Corrections.key(c), v)));
        assertEquals(v, s.pendingEntries().get(Corrections.key(c)), "as it came: never sent back without it, nor taken away");
        assertEquals(v, new WritingStyle(dir).pendingEntries().get(Corrections.key(c)), "kept so across a restart");
        StyleCorrection other = new StyleCorrection("e", "f");
        var big = came(other, 1).put("mood", "x".repeat(Corrections.MAX_JSON));
        assertFalse(s.adoptPending(java.util.Map.of(Corrections.key(other), big)), "no larger than one can be");
    }

    @Test
    void oneMadeOnAComputerWhoseClockIsAheadIsKeptAsItCame() {
        java.time.Instant t = java.time.Instant.parse("2026-12-30T10:00:00Z");
        WritingStyle s = new WritingStyle(dir, java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        StyleCorrection c = new StyleCorrection("a", "b");
        long ahead = t.plus(java.time.Duration.ofMinutes(15)).toEpochMilli();
        assertTrue(s.adoptPending(java.util.Map.of(Corrections.key(c), came(c, ahead))));
        assertEquals(ahead, app.unichat.Present.of(s.pendingEntries().get(Corrections.key(c))).get("at").asLong(), "changed, it would go back up, and back");
    }

    @Test
    void theSameCorrectionTwiceIsOneAndEveryComputerKeepsTheLater() {
        java.time.Instant t = java.time.Instant.parse("2026-12-30T10:00:00Z");
        WritingStyle s = new WritingStyle(dir, java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        s.addCorrection("ok", "Ok, nos vemos.");
        s.addCorrection("ok", "Ok, nos vemos.");
        assertEquals(1, s.pending().size(), "one, made when it was last");
        StyleCorrection c = new StyleCorrection("ok", "Ok, nos vemos.");
        String k = Corrections.key(c);
        long mine = app.unichat.Present.of(s.pendingEntries().get(k)).get("at").asLong();
        assertFalse(s.adoptPending(java.util.Map.of(k, came(c, mine - 1))), "the other's is older: mine goes up, it takes mine");
        assertTrue(s.adoptPending(java.util.Map.of(k, came(c, mine + 5))), "the other's is later: taken");
        assertEquals(mine + 5, app.unichat.Present.of(s.pendingEntries().get(k)).get("at").asLong());
        StyleCorrection withContext = new StyleCorrection("ok", "Ok, nos vemos.", "¿vienes?", null);
        boolean took = s.adoptPending(java.util.Map.of(k, came(withContext, mine + 5))); // the same moment, other words
        WritingStyle other = new WritingStyle(dir.resolve("other"), java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        other.adoptPending(java.util.Map.of(k, came(withContext, mine + 5)));
        other.adoptPending(java.util.Map.of(k, came(c, mine + 5)));
        assertEquals(other.pendingEntries(), s.pendingEntries(), "whichever came first, both keep the same (took: " + took + ")");
    }

    @Test
    void theLearnedKeptAreTheNewestByWhenLearnedWhereverLearned() {
        java.time.Instant t = java.time.Instant.parse("2026-12-30T10:00:00Z");
        WritingStyle here = new WritingStyle(dir.resolve("here"), java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        for (int i = 0; i < WritingStyle.MAX_LEARNED; i++) {
            here.addCorrection("aquí " + i, "Aquí " + i);
            here.used(here.pending());
        }
        java.util.Map<String, com.fasterxml.jackson.databind.@org.jspecify.annotations.Nullable JsonNode> there = new java.util.HashMap<>();
        for (int i = 0; i < WritingStyle.MAX_LEARNED; i++) {
            StyleCorrection c = new StyleCorrection("allá " + i, "Allá " + i);
            there.put(Corrections.key(c), came(c, t.plusSeconds(60 + i).toEpochMilli())); // learned after, elsewhere
        }
        assertTrue(here.adoptLearned(there));
        assertEquals(new java.util.TreeSet<>(there.keySet()), new java.util.TreeSet<>(here.learnedEntries().keySet()),
            "the newest 40, wherever learned: never this computer's by having been here first");
    }

    @Test
    void oneLearnedElsewhereThatIsntOneLeavesThePendingAsItWas() {
        java.time.Instant t = java.time.Instant.parse("2026-12-30T10:00:00Z");
        WritingStyle s = new WritingStyle(dir, java.time.Clock.fixed(t, java.time.ZoneOffset.UTC));
        s.addCorrection("a", "b");
        String k = Corrections.key(new StyleCorrection("a", "b"));
        var empty = com.fasterxml.jackson.databind.node.JsonNodeFactory.instance.objectNode();
        var aYearAhead = came(new StyleCorrection("a", "b"), t.plus(java.time.Duration.ofDays(365)).toEpochMilli());
        assertFalse(s.adoptLearned(java.util.Map.of(k, empty)));
        assertFalse(s.adoptLearned(java.util.Map.of(k, aYearAhead)));
        assertEquals(1, s.pending().size(), "still waiting: never lost unlearned");
        assertTrue(s.adoptLearned(java.util.Map.of(k, came(new StyleCorrection("a", "b"), t.toEpochMilli()))));
        assertEquals(0, s.pending().size(), "learned elsewhere: used up here");
    }

    @Test
    void onePendingElsewhereThatWasLearnedHereIsNeverLearnedAgain() {
        WritingStyle s = new WritingStyle(dir);
        s.addCorrection("a", "b");
        StyleCorrection c = new StyleCorrection("a", "b");
        var pendingThere = app.unichat.Present.of(s.pendingEntries().get(Corrections.key(c)));
        s.used(s.pending()); // learned here first
        assertFalse(s.adoptPending(java.util.Map.of(Corrections.key(c), pendingThere)), "the other's, still waiting there, is used up here");
        assertTrue(s.pending().isEmpty());
    }
}
