package app.unichat.cloud;

import app.unichat.api.CloudSync;


import app.unichat.Present;
import app.unichat.settings.Settings;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.ServerValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each chat's flags reach every computer, those that came from a server too (another computer may not be signed in to
 * that network, or its bridge may not say it): what only one computer knows reaches the others, a base agreed before
 * every flag counted moves over without losing anything, and once they agree nothing goes to and fro.
 */
class EveryFlagTravelsTest {
    private static final String PATH = "Unichat/Settings/prueba.json";
    private static final Instant T = Instant.parse("2026-12-07T08:00:00Z");
    private static final String DISCORD = "discordgo:1";
    private static final String TELEGRAM = "telegram:2";

    @TempDir Path dir;
    /** Every preferences file a test made: each writes on its own thread, waited for before the folder goes. */
    private final java.util.List<PreferencesFile> files = new java.util.ArrayList<>();

    /** One computer: its preferences file and the settings part's choices over it, adopting as the app does. */
    private static final class Computer {
        final PreferencesFile prefs;
        final EntriesPart part;

        Computer(String name, Path dir) {
            prefs = new PreferencesFile(dir.resolve(name + ".json"), dir.resolve(name + "-seen.json"));
            part = new EntriesPart(PATH, "test-" + name, dir.resolve(name), java.util.List.of(PreferenceEntries.family(prefs::json, prefs::replace)),
                new EntriesPart.Before(now -> Bundle.of(name, now, Map.of(), Bundle.readPreferences(prefs.json())),
                    old -> PreferenceEntries.tagged(old.preferences()),
                    live -> Bundle.of(name, Instant.EPOCH, Map.of(), PreferenceEntries.whole(live))));
        }

        boolean archived(String key) { return prefs.current(key).archived(); }

        void serverArchived(String key) { prefs.reconcile(key, new ServerValues(true, null, null, null, null, null, false)); }
    }

    private Computer computer(String name) {
        Computer c = new Computer(name, dir);
        files.add(c.prefs);
        return c;
    }

    @AfterEach
    void forget() {
        files.forEach(PreferencesFile::flush);
        for (String c : new String[] {"mac", "pc"}) Settings.get().set("cloud.base.test-" + c, null);
    }

    @Test
    void textsKeptByDefaultMakeNoEntryForAnyChat() throws Exception {
        Computer mac = computer("mac");
        for (int i = 0; i < 50; i++) {
            assertEquals(java.util.EnumSet.of(app.unichat.model.SaveKind.TEXTS), mac.prefs.saveKinds("discordgo:" + i, false));
            assertEquals(java.util.EnumSet.of(app.unichat.model.SaveKind.TEXTS), mac.prefs.saveKinds("discordgo:" + i, true));
        }
        assertEquals(Map.of(), PreferenceEntries.tagged(new com.fasterxml.jackson.databind.ObjectMapper().readTree(mac.prefs.json())),
                "the default is the default on every computer: nothing to send");
    }

    @Test
    void textsTurnedOffInAChatTravelAndTheOthersStayOnByDefault() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer mac = computer("mac");
            Computer pc = computer("pc");
            mac.prefs.chooseSaveKinds(DISCORD, false, java.util.Set.of()); // unticked in the chat's options
            assertEquals(SyncedPart.Action.UPLOAD, mac.part.sync(dav, T));
            assertEquals(SyncedPart.Action.ADOPT, pc.part.sync(dav, T.plusSeconds(1)));
            assertTrue(pc.prefs.saveKinds(DISCORD, false).isEmpty(), "off there too");
            assertEquals(java.util.EnumSet.of(app.unichat.model.SaveKind.TEXTS), pc.prefs.saveKinds(DISCORD, true), "its other side untouched");
            assertEquals(java.util.EnumSet.of(app.unichat.model.SaveKind.TEXTS), pc.prefs.saveKinds(TELEGRAM, false), "another chat as by default");
        }
    }

    @Test
    void aFlagThatCameFromAServerReachesTheOtherComputer() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer mac = computer("mac");
            Computer pc = computer("pc");
            mac.serverArchived(TELEGRAM); // only the Mac is signed in to Telegram
            assertEquals(SyncedPart.Action.UPLOAD, mac.part.sync(dav, T));
            assertEquals(SyncedPart.Action.ADOPT, pc.part.sync(dav, T.plusSeconds(1)));
            assertTrue(pc.archived(TELEGRAM), "archived there too");
        }
    }

    @Test
    void whatOnlyEachComputerKnowsEndsUpOnBothAndThenNothingMoves() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer mac = computer("mac");
            Computer pc = computer("pc");
            mac.serverArchived(TELEGRAM);
            pc.serverArchived(DISCORD);
            mac.part.sync(dav, T);
            assertEquals(SyncedPart.Action.UPLOAD, pc.part.sync(dav, T.plusSeconds(1)), "the Mac's taken in, and the merge goes up");
            assertTrue(pc.archived(TELEGRAM) && pc.archived(DISCORD), "its own kept");
            mac.part.sync(dav, T.plusSeconds(3));
            assertTrue(mac.archived(DISCORD) && mac.archived(TELEGRAM), "both on the Mac");
            for (int i = 4; i < 10; i += 2) {
                assertEquals(SyncedPart.Action.NOTHING, mac.part.sync(dav, T.plusSeconds(i)), "agreed: nothing to and fro");
                assertEquals(SyncedPart.Action.NOTHING, pc.part.sync(dav, T.plusSeconds(i + 1)));
            }
            mac.serverArchived(DISCORD); // its server says again what the PC said: no change
            assertEquals(SyncedPart.Action.NOTHING, mac.part.sync(dav, T.plusSeconds(20)));
        }
    }

    @Test
    void theAppsSettingsCarryAFlagFromAServerToAComputerNotSignedInThere() throws Exception {
        Map<String, String> portableWere = Settings.get().portable();
        Map<String, String> keysWere = VaultComputer.kept();
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = new VaultComputer(cloud, dir, "0ac3d8a5-67fb-4ff0-961d-aa7c9beb8d65", true);
            VaultComputer pc = new VaultComputer(cloud, dir, "e5e73dd8-169c-4545-b39b-1e4f92a489b0", true);
            PreferencesFile macPrefs = Present.of(mac.prefs);
            PreferencesFile pcPrefs = Present.of(pc.prefs);
            files.add(macPrefs);
            files.add(pcPrefs);
            pcPrefs.reconcile(DISCORD, new ServerValues(true, null, null, null, null, null, false));
            assertNullError(pc.round());
            macPrefs.reconcile(TELEGRAM, new ServerValues(true, null, null, null, null, null, false)); // only the Mac has Telegram
            assertNullError(mac.round());
            assertTrue(macPrefs.current(DISCORD).archived(), "the PC's came to the Mac");
            assertNullError(mac.round()); // what the Mac kept goes up
            assertNullError(pc.round());
            assertTrue(pcPrefs.current(TELEGRAM).archived(), "the Mac's Telegram archive reaches the PC");
            assertTrue(pcPrefs.current(DISCORD).archived());
        } finally {
            Settings.get().replacePortable(portableWere, k -> false);
            keysWere.forEach(Settings.get()::set);
        }
    }

    private static void assertNullError(CloudSync.Status s) {
        org.junit.jupiter.api.Assertions.assertNull(s.error(), String.valueOf(s.error()));
    }

    @Test
    void aBaseAgreedBeforeEveryFlagCountedSendsWhatItLeftOut() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            WebDav dav = new WebDav(cloud.url(), "u", "p");
            Computer mac = computer("mac");
            Computer pc = computer("pc");
            mac.part.sync(dav, T); // the account has the Mac's file as both agreed on it
            pc.part.sync(dav, T.plusSeconds(1));
            mac.serverArchived(TELEGRAM); // then a flag from the server: under the old hash, no change
            Bundle there = Bundle.of("mac", T, Map.of(), Bundle.readPreferences(pc.prefs.json())); // as a computer from before sent it
            dav.put(PATH, there.toBytes());
            Settings.get().set("cloud.base.test-mac", there.legacyHash()); // and kept its base
            Settings.get().set("cloud.base.test-pc", there.legacyHash());
            mac.prefs.flush();
            pc.prefs.flush();
            java.nio.file.Files.deleteIfExists(dir.resolve("mac").resolve("cloud-entries-test-mac.json")); // the new version starts
            java.nio.file.Files.deleteIfExists(dir.resolve("pc").resolve("cloud-entries-test-pc.json"));
            mac = computer("mac");
            pc = computer("pc");
            assertTrue(mac.archived(TELEGRAM));
            assertEquals(SyncedPart.Action.UPLOAD, mac.part.sync(dav, T.plusSeconds(2)), "what the file of before left out goes up");
            assertEquals(SyncedPart.Action.ADOPT, pc.part.sync(dav, T.plusSeconds(3)), "taken in");
            assertTrue(pc.archived(TELEGRAM), "and reaches the other computer");
            assertEquals(SyncedPart.Action.NOTHING, pc.part.sync(dav, T.plusSeconds(4)));
            assertEquals(SyncedPart.Action.NOTHING, mac.part.sync(dav, T.plusSeconds(5)), "agreed under the new hash");
        }
    }
}
