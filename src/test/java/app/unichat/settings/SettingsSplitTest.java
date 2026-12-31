package app.unichat.settings;

import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class SettingsSplitTest {
    @TempDir Path dir;

    /** Every Settings a test made: their writes run in the background, and must end before the folder is deleted. */
    private final java.util.List<Settings> made = new java.util.ArrayList<>();

    private Settings made(Settings s) {
        made.add(s);
        return s;
    }

    @org.junit.jupiter.api.AfterEach
    void writesEnd() {
        made.forEach(Settings::flush);
    }

    private String read(String name) throws IOException { return Files.readString(dir.resolve(name)); }

    /**
     * A change never waits for the disk: set() ran on the UI thread and wrote and synced two files holding the lock
     * every reader needs. Holding that lock here, the writer can't have written anything yet.
     */
    @Test void aChangeIsWrittenOffTheCallersThreadAndFlushWaitsForIt() throws IOException {
        var s = made(new Settings(dir));
        synchronized (s) {
            s.set("ui.theme", "DARK");
            assertFalse(Files.exists(dir.resolve("settings.properties")), "written by the caller, holding the lock");
        }
        s.flush();
        assertTrue(read("settings.properties").contains("ui.theme=DARK"));
    }

    @Test void machineKeysLiveApart() throws IOException {
        var s = made(new Settings(dir));
        s.setMatrixSession("https://h", "@a:h", "TOKEN", "DEV");
        s.set("ui.theme", "DARK");
        s.set("gif.tenor.key", "K");
        s.set("gif.tenor.enabled", "true");
        s.set("discord.guilds.paused", "1");
        s.set("window.width", "900");
        s.set("app.update.lastCheck", "1");
        s.flush();
        assertFalse(read("settings.properties").contains("TOKEN"));
        assertTrue(read("settings.properties").contains("ui.theme"));
        assertTrue(read("settings.properties").contains("gif.tenor.enabled"));
        for (String k : new String[] {"gif.tenor.key", "discord.guilds.paused", "window.width", "app.update.lastCheck"}) {
            assertFalse(read("settings.properties").contains(k), k);
        }
        assertTrue(read("session.properties").contains("TOKEN"));
        assertTrue(read("session.properties").contains("gif.tenor.key"));
        assertEquals("TOKEN", made(new Settings(dir)).accessToken());
        assertEquals("DARK", made(new Settings(dir)).getString("ui.theme"));
    }

    /**
     * The transcription command is run as it is: kept in the portable settings it went to the person's cloud, where
     * anyone able to write there chose what every computer of theirs runs (and a Mac's command broke Windows).
     */
    @Test void aCommandThisComputerRunsNeverTravels() throws IOException {
        var s = made(new Settings(dir));
        s.setSttCommand("/usr/local/bin/whisper {file}");
        s.set("stt.engine", "CUSTOM");
        s.flush();
        assertFalse(read("settings.properties").contains("stt."));
        assertTrue(read("session.properties").contains("stt.command"));
        assertEquals("/usr/local/bin/whisper {file}", made(new Settings(dir)).sttCommand());
    }

    /**
     * The lasting "Load older chats" limits are the person's ask, which every computer's bridge should follow; the
     * one-shot steps (and each step's own markers) are this computer's bridge's alone.
     */
    @Test void theLastingOlderChatsLimitsTravelAndTheOneShotStepsStay() {
        for (String k : new String[] {app.unichat.bridge.ChatLimits.TELEGRAM_EXTRA, app.unichat.bridge.ChatLimits.DISCORD_EXTRA,
                app.unichat.bridge.ChatLimits.LINKEDIN_ALL}) {
            assertFalse(Settings.staysOnThisMachine(k), k);
        }
        for (String k : new String[] {app.unichat.bridge.ChatLimits.GMESSAGES_ONCE, app.unichat.bridge.ChatLimits.INSTAGRAM_ONCE,
                "olderChats.whatsapp.groups", "olderChats.discord.at", "olderChats.telegram.login", "olderChats.telegram.done"}) {
            assertTrue(Settings.staysOnThisMachine(k), k);
        }
    }

    /**
     * "Not this version" goes to the person's other computers only sealed in the vault (`app/CloudKept`): in the plain
     * settings anyone holding the account could hide a release's notice everywhere. So the key itself stays here.
     */
    @Test void theDismissedUpdateAndWhatTheCheckHeardStayHere() {
        for (String k : new String[] {"app.update.dismissed", "app.update.latest", "app.update.url", "app.update.lastCheck"}) {
            assertTrue(Settings.staysOnThisMachine(k), k);
        }
    }

    /** The caches' budgets depend on this computer's disk, the AI program on what's installed on it. */
    @Test void theDiskBudgetsAndTheAiProgramAreEachComputersOwn() {
        for (String k : new String[] {"cache.mediaMb", "cache.stickerMb", "cache.stickerCount", "ai.engine"}) {
            assertTrue(Settings.staysOnThisMachine(k), k);
        }
        assertFalse(Settings.staysOnThisMachine("ai.enabled"));
    }

    /**
     * A key that travels now and was kept apart before (a lasting limit) moves to the portable file once; one kept apart
     * now moves the other way. Only a key named to travel ever leaves the machine's file: one that a mistake stopped
     * keeping apart stays where it is, never published by the move.
     */
    @Test void aKeyThatChangedSidesMovesToItsFileOnce() throws IOException {
        Files.writeString(dir.resolve("session.properties"),
                "matrix.accessToken=TOKEN\nolderChats.telegram.extra=200\napp.update.dismissed=1.5.4\nui.stray=1\n");
        Files.writeString(dir.resolve("settings.properties"), "ui.theme=DARK\ncache.mediaMb=5000\nai.engine=CODEX\n");
        for (int i = 0; i < 2; i++) {
            var s = made(new Settings(dir));
            s.flush();
            assertEquals("200", s.getString("olderChats.telegram.extra"));
            assertEquals("1.5.4", s.getString("app.update.dismissed"));
            assertEquals("5000", s.getString("cache.mediaMb"));
            assertEquals("CODEX", s.getString("ai.engine"));
            assertEquals(java.util.Map.of("ui.theme", "DARK", "olderChats.telegram.extra", "200"), s.portable());
            assertTrue(read("settings.properties").contains("olderChats.telegram.extra"));
            assertFalse(read("session.properties").contains("olderChats"));
            assertTrue(read("session.properties").contains("cache.mediaMb"));
            assertTrue(read("session.properties").contains("ui.stray"), "never moved out by elimination");
            assertFalse(read("settings.properties").contains("ai.engine"));
            assertTrue(read("session.properties").contains("TOKEN"));
        }
    }

    /** A phone-link notice dismissed here is this computer's: another one still says its own. */
    @Test void aPhoneLinkNoticeDismissedStaysOnThisMachine() {
        assertTrue(Settings.staysOnThisMachine(app.unichat.service.PhoneLinkDismissals.key(app.unichat.model.Network.WHATSAPP)));
    }

    @Test void anOldFileIsMigratedOnceAndTwiceIsHarmless() throws IOException {
        Files.writeString(dir.resolve("settings.properties"), "matrix.accessToken=TOKEN\nui.theme=DARK\n");
        Files.writeString(dir.resolve("settings.properties.docker-backup"), "matrix.accessToken=OLD\n");
        for (int i = 0; i < 2; i++) {
            var s = made(new Settings(dir));
            s.flush();
            assertEquals("TOKEN", s.accessToken());
            assertEquals("DARK", s.getString("ui.theme"));
            assertTrue(read("session.properties").contains("TOKEN"));
            assertFalse(read("settings.properties").contains("TOKEN"));
            assertTrue(read("settings.properties").contains("ui.theme"));
            assertFalse(read("session.properties").contains("ui.theme"));
            assertFalse(Files.exists(dir.resolve("settings.properties.docker-backup")));
        }
    }

    @Test void aCrashBetweenWritesKeepsTheSession() throws IOException {
        Files.writeString(dir.resolve("session.properties"), "matrix.accessToken=NEW\n");
        Files.writeString(dir.resolve("settings.properties"), "matrix.accessToken=OLD\nui.theme=DARK\n");
        var s = made(new Settings(dir));
        s.flush();
        assertEquals("NEW", s.accessToken());
        assertFalse(read("settings.properties").contains("matrix.accessToken"));
        assertEquals("NEW", made(new Settings(dir)).accessToken());
    }

    @Test void aFailedSaveKeepsThePreviousFile() throws IOException {
        var s = made(new Settings(dir));
        s.set("ui.theme", "DARK");
        s.flush();
        String before = read("settings.properties");
        assumeTrue(dir.toFile().setWritable(false) && !Files.isWritable(dir));
        try {
            assertDoesNotThrow(() -> {
                s.set("ui.theme", "LIGHT");
                s.flush();
            });
            assertEquals(before, read("settings.properties"));
        } finally {
            assertTrue(dir.toFile().setWritable(true), "writable again, so the temp folder can be deleted");
        }
    }

    /** The session file and its folder (the vault's keys, the core's link, the texts) are the person's alone, on every system. */
    @Test void theSessionAndItsFolderAreTheOwnersAlone() throws IOException {
        var s = made(new Settings(dir));
        s.setMatrixSession("https://h", "@a:h", "TOKEN", null);
        s.flush();
        app.unichat.OwnerOnly.file(dir.resolve("session.properties"));
        app.unichat.OwnerOnly.folder(dir);
    }

    @SuppressFBWarnings(value = "OVERLY_PERMISSIVE_FILE_PERMISSION", justification = "the test opens a file's or folder's permissions on purpose, to see what the code does with it")
    @Test void theSessionFileIsOwnerOnlyEvenOverAWideLeftoverTemp() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path leftover = Files.writeString(dir.resolve("session.properties.tmp"), "old");
        Files.setPosixFilePermissions(leftover, PosixFilePermissions.fromString("rw-r--r--"));
        var s = made(new Settings(dir));
        s.setMatrixSession("https://h", "@a:h", "TOKEN", null);
        s.flush();
        assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(dir.resolve("session.properties"))));
        assertFalse(Files.exists(leftover));
    }

    @Test void theSecretsNeverGoThroughALeftoverTemp() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path elsewhere = Files.writeString(dir.resolve("elsewhere"), "");
        Files.createSymbolicLink(dir.resolve("session.properties.tmp"), elsewhere);
        var s = made(new Settings(dir));
        s.setMatrixSession("https://h", "@a:h", "TOKEN", null);
        s.flush();
        assertEquals("", Files.readString(elsewhere));
        assertTrue(read("session.properties").contains("TOKEN"));
    }

    @Test void clearSessionEmptiesTheSessionFile() throws IOException {
        var s = made(new Settings(dir));
        s.setMatrixSession("https://h", "@a:h", "TOKEN", null);
        s.flush();
        assertTrue(read("session.properties").contains("TOKEN"));
        s.clearSession();
        s.flush();
        assertFalse(read("session.properties").contains("TOKEN"));
        assertNull(made(new Settings(dir)).accessToken());
    }

    /**
     * A file that couldn't be read at start (antivirus or OneDrive holding it a moment on Windows) was taken as empty,
     * and the first setting changed wrote that emptiness over it: logged out, every choice gone.
     */
    @Test void aFileThatCouldntBeReadIsNeverWrittenOver() throws IOException {
        assumeTrue(dir.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Path settings = Files.writeString(dir.resolve("settings.properties"), "ui.theme=DARK\n");
        Path session = Files.writeString(dir.resolve("session.properties"), "matrix.accessToken=TOKEN\n");
        var locked = PosixFilePermissions.fromString("---------");
        var open = PosixFilePermissions.fromString("rw-------");
        Files.setPosixFilePermissions(settings, locked);
        Files.setPosixFilePermissions(session, locked);
        var s = made(new Settings(dir));
        s.set("ui.accent", "#123456");
        s.set("window.width", "900");
        s.flush();
        Files.setPosixFilePermissions(settings, open);
        Files.setPosixFilePermissions(session, open);
        assertEquals("DARK", made(new Settings(dir)).getString("ui.theme"));
        assertEquals("TOKEN", made(new Settings(dir)).accessToken());

        // Readable again by the next save: what was there and what changed meanwhile, both kept.
        Files.setPosixFilePermissions(settings, locked);
        var later = made(new Settings(dir));
        Files.setPosixFilePermissions(settings, open);
        later.set("ui.accent", "#654321");
        later.flush();
        var again = made(new Settings(dir));
        assertEquals("DARK", again.getString("ui.theme"));
        assertEquals("#654321", again.getString("ui.accent"));
    }
}
