package app.unichat.cloud;


import app.unichat.Present;
import app.unichat.cloud.SyncedPart.Action;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Two computers on one account: what one changes reaches the other, and nothing goes to and fro. */
class SyncedPartTest {
    private static final String PATH = "Unichat/Settings/prueba.json";
    private static final Instant T = Instant.parse("2026-11-10T08:00:00Z");

    /** One computer's settings, in memory. */
    private static final class Computer {
        final Map<String, String> settings = new TreeMap<>();
        final SyncedPart part;

        Computer(String name) {
            part = new SyncedPart(PATH, "test-" + name, now -> Bundle.of(name, now, settings, null), theirs -> {
                settings.clear();
                settings.putAll(theirs.settings());
            });
        }
    }

    @AfterEach
    void forget() {
        for (String c : new String[] {"a", "b"}) Settings.get().set("cloud.base.test-" + c, null);
    }

    @Test
    void theRules() {
        assertEquals(Action.UPLOAD, SyncedPart.decide("x", null, null, T, T), "the account has none: it goes up");
        assertEquals(Action.NOTHING, SyncedPart.decide("x", "x", "y", T, T), "the same");
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", null, T, T), "first time here: the account's is taken");
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", "x", T, T), "only the account changed");
        assertEquals(Action.UPLOAD, SyncedPart.decide("x", "y", "y", T, T), "only this computer changed");
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", "z", T, T.plusSeconds(1)), "both: the newer, theirs");
        assertEquals(Action.UPLOAD, SyncedPart.decide("x", "y", "z", T.plusSeconds(1), T), "both: the newer, mine");
    }

    @Test
    void aMergedPartNeverWritesOverAnAccountsCopyThatChanged() {
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", "z", T.plusSeconds(1), T, true), "both changed, mine newer: merged first");
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", null, T, T, true), "first time here: merged");
        assertEquals(Action.ADOPT, SyncedPart.decide("x", "y", "x", T, T, true), "only the account changed");
        assertEquals(Action.UPLOAD, SyncedPart.decide("x", "y", "y", T, T, true), "only this computer changed: it goes up");
        assertEquals(Action.UPLOAD, SyncedPart.decide("x", null, "y", T, T, true), "the account has none");
        assertEquals(Action.NOTHING, SyncedPart.decide("x", "x", "y", T, T, true));
    }

    @Test
    void aMergedPartTakesTheAccountsInEvenWhenItsOwnChangeIsNewer() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Map<String, String> mine = new TreeMap<>(Map.of("gif.giphy.key", "mio"));
            SyncedPart a = SyncedPart.merged(PATH, "test-a", now -> Bundle.of("a", now, mine, null), theirs -> {
                boolean more = !theirs.settings().keySet().containsAll(mine.keySet()); // as adoptVaultSecrets: a key only here stays
                theirs.settings().forEach(mine::putIfAbsent);
                return more;
            });
            assertEquals(Action.UPLOAD, a.sync(dav, T));
            dav.put(PATH, Bundle.of("b", T.plusSeconds(5), Map.of("gif.giphy.key", "mio", "gif.tenor.key", "suyo"), null).toBytes());
            mine.put("server.telegram.apiId", "12345"); // changed here after the account's, as secrets merge
            assertEquals(Action.ADOPT, a.sync(dav, T.plusSeconds(10)), "merged, never a blind upload");
            assertEquals("suyo", mine.get("gif.tenor.key"));
            assertEquals(Action.UPLOAD, a.sync(dav, T.plusSeconds(20)), "then what it holds more goes up");
            assertEquals(Map.of("gif.giphy.key", "mio", "gif.tenor.key", "suyo", "server.telegram.apiId", "12345"),
                Present.of(Bundle.parse(dav.get(PATH))).settings());
        }
    }

    @Test
    void whatOneComputerChangesReachesTheOtherAndStops() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.settings.put("ui.theme", "DARK");
            assertEquals(Action.UPLOAD, a.part.sync(dav, T), "the first computer fills the account");
            b.settings.put("ui.theme", "LIGHT");
            assertEquals(Action.ADOPT, b.part.sync(dav, T), "the second one takes it");
            assertEquals("DARK", b.settings.get("ui.theme"));

            b.settings.put("ui.accent", "#FF0000");
            assertEquals(Action.UPLOAD, b.part.sync(dav, T.plusSeconds(60)));
            assertEquals(Action.ADOPT, a.part.sync(dav, T.plusSeconds(60)));
            assertEquals("#FF0000", a.settings.get("ui.accent"), "and back the other way");

            int puts = cloud.puts.get();
            int gets = cloud.gets.get();
            assertEquals(Action.NOTHING, a.part.sync(dav, T.plusSeconds(120)));
            assertEquals(Action.NOTHING, b.part.sync(dav, T.plusSeconds(120)));
            assertEquals(puts, cloud.puts.get(), "nothing goes up again");
            assertEquals(gets, cloud.gets.get(), "nor down: each one's stamp says it already has it");
        }
    }

    @Test
    void bothChangedTheNewerWins() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer a = new Computer("a");
            Computer b = new Computer("b");
            a.part.sync(dav, T);
            b.part.sync(dav, T);
            a.settings.put("ui.theme", "DARK");
            a.part.sync(dav, T.plusSeconds(10)); // a's change went up at 10
            b.settings.put("ui.theme", "LIGHT");
            assertEquals(Action.UPLOAD, b.part.sync(dav, T.plusSeconds(20)), "b changed later: b wins");
            assertEquals(Action.ADOPT, a.part.sync(dav, T.plusSeconds(30)));
            assertEquals("LIGHT", a.settings.get("ui.theme"));
        }
    }
}
