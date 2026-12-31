package app.unichat.cloud;

import app.unichat.Present;
import app.unichat.api.CloudSync;
import app.unichat.service.PreferencesFile;
import app.unichat.service.PreferencesFile.Flag;
import app.unichat.service.PreferencesFile.ServerValues;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Two computers' rounds over one account, as the app runs them: the settings and every chat's choices are merged per
 * setting, per chat and flag and per folder, so what each computer changed stands on both, a removal sticks, a change
 * made before a session's first round counts, and a bridge repeating itself moves nothing.
 */
class ChoicesAcrossComputersTest {
    private static final String MAC = "0ac3d8a5-67fb-4ff0-961d-aa7c9beb8d65";
    private static final String PC = "e5e73dd8-169c-4545-b39b-1e4f92a489b0";

    @TempDir Path dir;
    private Map<String, String> portableWere;
    private Map<String, String> keysWere;
    private final List<PreferencesFile> files = new ArrayList<>();

    @BeforeEach
    void keep() {
        portableWere = Settings.get().portable();
        keysWere = VaultComputer.kept();
    }

    @AfterEach
    void putBack() {
        files.forEach(PreferencesFile::flush);
        Settings.get().replacePortable(portableWere, k -> false);
        keysWere.forEach(Settings.get()::set);
    }

    private VaultComputer computer(FakeDav cloud, String machine) throws java.io.IOException {
        VaultComputer c = new VaultComputer(cloud, dir, machine, true);
        files.add(Present.of(c.prefs));
        return c;
    }

    private static PreferencesFile prefs(VaultComputer c) {
        return Present.of(c.prefs);
    }

    private static void ok(CloudSync.Status s) {
        assertNull(s.error(), String.valueOf(s.error()));
    }

    @Test
    void eachComputersChoiceForAnotherChatStandsOnBoth() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            prefs(mac).choose("telegram:1", Flag.ARCHIVED, true); // both choose before either's next round
            prefs(pc).choose("discordgo:2", Flag.MUTED, true);
            ok(mac.round());
            ok(pc.round()); // the PC's file is the newer: the Mac's archive isn't its to undo
            ok(mac.round());
            for (VaultComputer c : List.of(mac, pc)) {
                assertTrue(prefs(c).current("telegram:1").archived(), "the Mac's archive");
                assertTrue(prefs(c).current("discordgo:2").muted(), "the PC's mute");
            }
        }
    }

    @Test
    void eachComputersSettingStandsOnBoth() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            mac.set("ui.theme", "DARK");
            pc.set("ui.accent", "#FF0000");
            ok(mac.round());
            ok(pc.round());
            ok(mac.round());
            for (VaultComputer c : List.of(mac, pc)) {
                assertEquals("DARK", c.get("ui.theme"));
                assertEquals("#FF0000", c.get("ui.accent"));
            }
        }
    }

    @Test
    void aFolderDeletedOnOneComputerStaysDeletedThroughTheOthersLaterChange() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            String work = prefs(mac).createFolder("Work");
            prefs(mac).setInFolder(work, "telegram:1", true);
            ok(mac.round());
            ok(pc.round());
            assertEquals(List.of("telegram:1"), prefs(pc).folders().getFirst().chatKeys(), "the folder reached the PC");
            prefs(mac).deleteFolder(work);
            ok(mac.round());
            prefs(pc).choose("discordgo:2", Flag.FAVORITE, true); // later, and unrelated
            ok(pc.round());
            ok(mac.round());
            assertTrue(prefs(pc).folders().isEmpty(), "gone on the PC");
            assertTrue(prefs(mac).folders().isEmpty(), "and never back on the Mac");
            assertTrue(prefs(mac).current("discordgo:2").favorite());
        }
    }

    @Test
    void aChatTakenOutOfAFolderOnOneComputerAndAnotherPutInOnTheOtherBothStand() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            String work = prefs(mac).createFolder("Work");
            prefs(mac).setInFolder(work, "telegram:1", true);
            ok(mac.round());
            ok(pc.round());
            prefs(mac).setInFolder(work, "telegram:1", false);
            prefs(pc).setInFolder(work, "discordgo:2", true);
            ok(mac.round());
            ok(pc.round());
            ok(mac.round());
            for (VaultComputer c : List.of(mac, pc)) assertEquals(List.of("discordgo:2"), prefs(c).folders().getFirst().chatKeys());
        }
    }

    @Test
    void aChangeMadeBeforeASessionsFirstRoundIsNeverLost() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            mac.set("ui.accent", "#00FF00");
            ok(mac.round()); // the Mac's change is in the account
            VaultComputer again = pc.restarted();
            again.set("ui.theme", "DARK"); // chosen on the PC as it started, before its first round
            ok(again.round());
            ok(mac.round());
            assertEquals("DARK", mac.get("ui.theme"), "the PC's change reached the Mac");
            assertEquals("#00FF00", again.get("ui.accent"), "and the Mac's the PC");
            assertEquals("DARK", again.get("ui.theme"));
        }
    }

    @Test
    void aBridgeSayingAgainWhatItSaidMovesNothing() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ServerValues archived = new ServerValues(true, null, null, null, null, null, false);
            prefs(mac).reconcile("telegram:1", archived);
            ok(mac.round());
            ok(pc.round());
            assertTrue(prefs(pc).current("telegram:1").archived(), "a server's flag travels");
            prefs(pc).reconcile("telegram:1", archived); // the PC's bridge says it too
            ok(pc.round());
            ok(mac.round());
            int puts = cloud.puts.get();
            for (int i = 0; i < 3; i++) {
                prefs(mac).reconcile("telegram:1", archived);
                prefs(pc).reconcile("telegram:1", archived);
                ok(mac.round());
                ok(pc.round());
            }
            assertEquals(puts, cloud.puts.get(), "nothing goes up again");
            prefs(pc).choose("telegram:1", Flag.ARCHIVED, false); // the person takes it out of the archive
            ok(pc.round());
            prefs(mac).reconcile("telegram:1", archived); // the Mac's bridge repeats itself: no news
            ok(mac.round());
            assertFalse(prefs(mac).current("telegram:1").archived(), "the person's choice stands");
        }
    }

    /**
     * Both computers on Unichat 1.5.3 and earlier: the favourites a bridge's pin made are in their files (the Mac's
     * travelled there, one only the PC has). Opened by this Unichat and synced, each is a pin on both and never a
     * favourite, the person's own favourite stays, and nothing goes up again once settled.
     */
    @Test
    void aServersFavouriteMovedToThePinReachesTheOtherComputer() throws Exception {
        String wrong = "{\"favorite\":true,\"fromServer\":[\"favorite\"]}";
        olderFile(PC, "{\"telegram:1\":" + wrong + ",\"telegram:3\":" + wrong + "}");
        olderFile(MAC, "{\"telegram:1\":" + wrong + ",\"discordgo:2\":{\"favorite\":true}}");
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer pc = computer(cloud, PC);
            VaultComputer mac = computer(cloud, MAC);
            ok(pc.round());
            ok(mac.round());
            ok(pc.round());
            for (VaultComputer c : List.of(mac, pc)) {
                for (String key : List.of("telegram:1", "telegram:3")) {
                    assertFalse(prefs(c).current(key).favorite(), key + ": no longer a favourite");
                    assertTrue(prefs(c).current(key).pinned(), key + ": pinned to the top, as on the phone");
                }
                assertTrue(prefs(c).current("discordgo:2").favorite(), "the person's favourite stays");
            }
            ok(mac.round());
            ok(pc.round()); // each one's base catches up with what it took in
            int puts = cloud.puts.get();
            for (int i = 0; i < 3; i++) {
                ok(mac.round());
                ok(pc.round());
            }
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again, no computer takes it back");
        }
    }

    /**
     * The upgrade as it happens: both computers still on 1.5.3, the PC's wrong favourite (a server's) in the account and
     * taken in by the Mac beside the Mac's own favourite; then each runs this Unichat on its folder and settings. The
     * wrong favourite leaves the account and both computers, the pin takes its place, and the person's stays.
     */
    @Test
    void anAccountHoldingAnOlderUnichatsServerFavouriteLetsGoOfIt() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer oldPc = VaultComputer.older(cloud, dir, PC,
                    "{\"version\":1,\"chats\":{\"telegram:1\":{\"favorite\":true,\"fromServer\":[\"favorite\"]}},\"folders\":[]}");
            VaultComputer oldMac = VaultComputer.older(cloud, dir, MAC,
                    "{\"version\":1,\"chats\":{\"discordgo:2\":{\"favorite\":true}},\"folders\":[]}");
            ok(oldPc.round()); // the server's favourite goes up as 1.5.3 sent it
            ok(oldMac.round());
            String macHeld = new String(Present.of(oldMac.olderFile).get(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(macHeld.contains("\"telegram:1\":{\"favorite\":true,\"fromServer\":[\"favorite\"]}"),
                    "the wrong favourite reached the Mac: " + macHeld);
            VaultComputer pc = upgraded(cloud, oldPc);
            VaultComputer mac = upgraded(cloud, oldMac);
            for (int i = 0; i < 2; i++) {
                ok(pc.round());
                ok(mac.round());
            }
            for (VaultComputer c : List.of(mac, pc)) {
                assertFalse(prefs(c).current("telegram:1").favorite(), "no longer a favourite");
                assertTrue(prefs(c).current("telegram:1").pinned(), "pinned to the top, as on the phone");
                assertTrue(prefs(c).current("discordgo:2").favorite(), "the person's favourite stays");
            }
            int puts = cloud.puts.get();
            for (int i = 0; i < 3; i++) {
                ok(mac.round());
                ok(pc.round());
            }
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    /** This Unichat on {@code older}'s folder, with its file and settings as the older one left them. */
    private VaultComputer upgraded(FakeDav cloud, VaultComputer older) throws java.io.IOException {
        java.nio.file.Files.write(older.data.resolve("preferences.json"), Present.of(older.olderFile).get());
        VaultComputer now = computer(cloud, Present.of(older.get("cloud.machine")));
        now.values.putAll(older.values);
        return now;
    }

    /** A preferences file as Unichat 1.5.3 left it on {@code machine}, with these chats. */
    private void olderFile(String machine, String chats) throws java.io.IOException {
        Path data = java.nio.file.Files.createDirectories(dir.resolve(machine));
        java.nio.file.Files.writeString(data.resolve("preferences.json"), "{\"version\":1,\"chats\":" + chats + ",\"folders\":[]}");
    }

    /**
     * What the person asked of "Load older chats" that lasts (how many more chats each bridge brings) reaches the other
     * computer; the one-shot steps stay where they ran, and the update dismissed goes only sealed (never in these plain
     * settings). Settled, nothing goes up again.
     */
    @Test
    void theLastingOlderChatsLimitsTravelAndTheOneShotStepsStay() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            mac.set("olderChats.telegram.extra", "200").set("olderChats.discord.extra", "50").set("olderChats.linkedin.all", "true")
                .set("olderChats.instagram.once", "true").set("app.update.dismissed", "1.5.6").set("app.update.latest", "1.5.6");
            ok(mac.round());
            ok(pc.round());
            assertEquals("200", pc.get("olderChats.telegram.extra"));
            assertEquals("50", pc.get("olderChats.discord.extra"));
            assertEquals("true", pc.get("olderChats.linkedin.all"));
            assertNull(pc.get("app.update.dismissed"), "never through the plain settings");
            assertNull(pc.get("olderChats.instagram.once"), "a one-shot step is the Mac's bridge's alone");
            assertNull(pc.get("app.update.latest"), "what the Mac's check heard is about the Mac's install");
            ok(mac.round());
            int puts = cloud.puts.get();
            ok(pc.round());
            ok(mac.round());
            assertEquals(puts, cloud.puts.get(), "settled: nothing goes up again");
        }
    }

    /**
     * The caches' budgets fit each computer's disk and the AI program what's installed on it: each computer keeps its
     * own, whatever the other sets, and no value of them goes to the account.
     */
    @Test
    void theDiskBudgetsAndTheAiProgramNeverTravel() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            pc.set("cache.mediaMb", "500").set("ai.engine", "CLAUDE");
            ok(mac.round());
            ok(pc.round());
            mac.set("cache.mediaMb", "10000").set("cache.stickerMb", "4096").set("cache.stickerCount", "5000").set("ai.engine", "CODEX")
                .set("ui.theme", "DARK");
            ok(mac.round());
            ok(pc.round());
            assertEquals("DARK", pc.get("ui.theme"), "the round went through");
            assertEquals("500", pc.get("cache.mediaMb"));
            assertNull(pc.get("cache.stickerMb"));
            assertNull(pc.get("cache.stickerCount"));
            assertEquals("CLAUDE", pc.get("ai.engine"));
            byte[] file = Present.of(cloud.files.get(CloudAccount.SETTINGS_FILE));
            String text = new String(file, java.nio.charset.StandardCharsets.UTF_8);
            for (String k : List.of("cache.mediaMb", "cache.stickerMb", "cache.stickerCount", "ai.engine")) {
                assertFalse(text.contains(k), k + " stays on its computer");
            }
        }
    }

    /**
     * A computer that sent a disk budget while it travelled (its ledger saw it) never sends it as removed once it became
     * each computer's own: a Unichat of before on the other computer would take the removal and lose its own value.
     */
    @Test
    void aKeyThatBecameEachComputersOwnIsNeverSentAsRemoved() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            ok(mac.round());
            String key = Stamps.key(SettingsEntries.TAG, "cache.mediaMb");
            var json = new com.fasterxml.jackson.databind.ObjectMapper();
            Path ledger = mac.data.resolve("cloud-entries-settings.json");
            var n = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(ledger.toFile());
            ((com.fasterxml.jackson.databind.node.ObjectNode) n.get("seen")).put(key, "8000"); // sent by the Unichat of before
            ((com.fasterxml.jackson.databind.node.ObjectNode) n.get("entries")).putObject(key).put("at", "2026-12-01T00:00:00Z").put("v", "8000");
            json.writeValue(ledger.toFile(), n);
            planted(cloud, "cache.mediaMb", "8000");
            mac = mac.restarted();
            mac.set("cache.mediaMb", "8000"); // kept apart here now
            ok(mac.round());
            ok(mac.round());
            var entries = Present.of(EntriesPart.entriesOf(Present.of(cloud.files.get(CloudAccount.SETTINGS_FILE))));
            assertFalse(Present.of(entries.get(key)).gone(), "never a removal for the other computers to take");
        }
    }

    @Test
    void theCloudsSwitchesAndLoginAreEachComputersOwnWhateverTheAccountSays() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            pc.set(CloudAccount.MEDIA_SWITCH, "false"); // "Upload media" off on the PC
            mac.set(CloudAccount.MEDIA_SWITCH, "true");
            mac.set("ui.theme", "DARK");
            ok(mac.round());
            byte[] file = Present.of(cloud.files.get(CloudAccount.SETTINGS_FILE));
            planted(cloud, CloudAccount.MEDIA_SWITCH, "true"); // put in through the account
            ok(pc.round());
            assertEquals("DARK", pc.get("ui.theme"));
            assertEquals("false", pc.get(CloudAccount.MEDIA_SWITCH), "the account never turns this computer's uploads on");
            for (String secret : List.of("cloud.url", "cloud.user", "cloud.secret", "cloud.machine", "cloud.base.settings",
                    CloudAccount.MEDIA_SWITCH, CloudAccount.SETTINGS_SWITCH)) {
                assertNull(PartFiles.setting(file, secret), secret + " stays on its computer");
            }
        }
    }

    @Test
    void syncSettingsTurnedOffHereKeepsTheAccountOutWhateverItSays() throws Exception {
        try (FakeDav cloud = new FakeDav("u", "p")) {
            VaultComputer mac = computer(cloud, MAC);
            VaultComputer pc = computer(cloud, PC);
            ok(mac.round());
            ok(pc.round());
            pc.set(CloudAccount.SETTINGS_SWITCH, "false"); // off on the PC
            mac.set("ui.theme", "DARK");
            ok(mac.round());
            planted(cloud, CloudAccount.SETTINGS_SWITCH, "true"); // the account says "on", as late as can be
            planted(cloud, CloudAccount.MEDIA_SWITCH, "true");
            ok(pc.round());
            assertEquals("false", pc.get(CloudAccount.SETTINGS_SWITCH), "still off: the account can't turn it on");
            assertNull(pc.get("ui.theme"), "nothing came while it's off");
            pc.set("ui.theme", "LIGHT");
            ok(pc.round());
            ok(mac.round());
            assertEquals("DARK", mac.get("ui.theme"), "nor went");
        }
    }

    /** {@code key} set to {@code value} in the account's settings file, stamped later than anything (anyone may write there). */
    private static void planted(FakeDav cloud, String key, String value) throws java.io.IOException {
        var json = new com.fasterxml.jackson.databind.ObjectMapper();
        var file = (com.fasterxml.jackson.databind.node.ObjectNode) json.readTree(cloud.files.get(CloudAccount.SETTINGS_FILE));
        ((com.fasterxml.jackson.databind.node.ObjectNode) file.get("entries")).putObject(Stamps.key(SettingsEntries.TAG, key))
            .put("at", java.time.Instant.now().plusSeconds(3600).toString()).put("v", value);
        cloud.put(CloudAccount.SETTINGS_FILE, json.writeValueAsBytes(file));
    }
}
