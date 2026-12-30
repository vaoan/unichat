package app.unichat.service;

import app.unichat.service.PreferencesFile.Flag;
import app.unichat.service.PreferencesFile.ServerValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Each chat's flags as they travel between computers: the file the cloud merged taken in whole (what only this
 * computer's server said is in it already, {@code cloud/ChoicesAcrossComputersTest}); and a server saying again what it
 * said before never undoes what came from elsewhere, while anything new it says still counts.
 */
class PreferencesAcrossComputersTest {
    private static final String K = "discordgo:1";
    private static final String OTHER = "telegram:2";

    @TempDir Path dir;
    private final List<PreferencesFile> opened = new ArrayList<>();

    private PreferencesFile open(String name) {
        PreferencesFile p = new PreferencesFile(dir.resolve(name + ".json"), dir.resolve(name + "-seen.json"));
        opened.add(p);
        return p;
    }

    @AfterEach
    void flushAll() {
        opened.forEach(PreferencesFile::flush);
    }

    private static ServerValues archived(boolean on) {
        return new ServerValues(on, null, null, null, null, null, false);
    }

    @Test
    void aServerSayingAgainWhatItSaidNeverUndoesWhatCameFromAnotherComputer() {
        PreferencesFile here = open("here");
        assertTrue(here.reconcile(K, archived(true)).archived());
        PreferencesFile there = open("there");
        there.reconcile(K, archived(true));
        there.reconcile(K, archived(false)); // un-archived on the phone, seen there first
        assertTrue(here.replace(there.json()));
        assertFalse(here.current(K).archived(), "the other computer's news taken in");
        assertFalse(here.reconcile(K, archived(true)).archived(), "this server only says again what it said before");
    }

    @Test
    void somethingNewFromTheServerStillCounts() {
        PreferencesFile here = open("here");
        here.reconcile(K, archived(true));
        PreferencesFile there = open("there");
        there.reconcile(K, archived(false));
        here.replace(there.json());
        assertFalse(here.reconcile(K, archived(false)).archived(), "un-archived here too");
        assertTrue(here.reconcile(K, archived(true)).archived(), "archived again on the phone: news, it counts");
    }

    @Test
    void theFileTakenInIsTheWholeOfIt() {
        PreferencesFile here = open("here");
        here.reconcile(OTHER, archived(true));
        PreferencesFile there = open("there");
        there.choose(K, Flag.ARCHIVED, true);
        assertTrue(here.replace(there.json()));
        assertTrue(here.current(K).archived(), "the file's choice");
        assertFalse(here.current(OTHER).archived(), "nothing kept apart: the merge before it holds what only this computer's server said");
    }

    @Test
    void whereBothSayItTheOtherComputersValueWins() {
        PreferencesFile here = open("here");
        here.reconcile(K, archived(true));
        PreferencesFile there = open("there");
        there.choose(K, Flag.ARCHIVED, false);
        here.replace(there.json());
        assertFalse(here.current(K).archived());
        assertFalse(here.reconcile(K, archived(true)).archived(), "a choice from the other computer beats this server too");
    }
}
