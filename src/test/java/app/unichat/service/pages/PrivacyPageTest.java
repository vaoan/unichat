package app.unichat.service.pages;

import app.unichat.api.AppLogs;
import app.unichat.api.AppUpdates;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Item;
import app.unichat.api.SettingsPages.Option;
import app.unichat.service.FakeLogs;
import app.unichat.service.FakeUpdates;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

/** Ajustes → Privacidad, as the core draws it for any window. */
class PrivacyPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final app.unichat.api.BridgeReleases bridgesBefore = Core.bridgeReleases();
    private final AppLogs logsBefore = Core.logs();
    private final AppUpdates updatesBefore = Core.updates();

    @BeforeEach
    void prefs() { Core.use(new MemoryPreferences(dir)); }

    @AfterEach
    void back() {
        Core.use(before);
        Core.use(logsBefore);
        Core.use(updatesBefore);
        Core.use(bridgesBefore);
    }

    @Test
    void theChoicesAreTheJavaWindowsWithTheirNames() {
        Drawn d = new PrivacyPage().draw(Contexts.plain());
        assertEquals(List.of("500 MB", "1 GB", "5 GB"), d.item("privacy.media").options().stream().map(Option::label).toList());
        assertEquals(List.of("ALWAYS", "ON_REPLY", "NEVER"), d.item("privacy.readReceipts").options().stream().map(Option::id).toList());
        assertEquals(List.of("200", "500", "1000", "2000"), d.item("privacy.stickerCount").options().stream().map(Option::id).toList());
        assertEquals(List.of("256", "1024", "2048", "5120"), d.item("privacy.stickerMb").options().stream().map(Option::id).toList());
        assertEquals(Core.preferences().dir().toString(), d.item("privacy.dataFolder").help());
        d.set("privacy.media", "1024");
        d.set("privacy.readReceipts", "NEVER");
        assertEquals(1024, Core.preferences().mediaCacheMb());
        assertEquals(Preferences.ReadReceipts.NEVER, Core.preferences().readReceipts());
    }

    @Test
    void choosingFewerDaysDeletesOlderLogs() {
        FakeLogs logs = new FakeLogs();
        Core.use(logs);
        new PrivacyPage().draw(Contexts.plain()).set("privacy.logsAfter", "1");
        assertEquals(1, Core.preferences().logRetentionDays());
        assertEquals(List.of(Duration.ofDays(1)), logs.deleted());
    }

    @Test
    void clearingSaysItIsWorkingThenDone() throws Exception {
        FakeLogs logs = new FakeLogs();
        Core.use(logs);
        java.util.concurrent.Semaphore told = new java.util.concurrent.Semaphore(0);
        Context c = Contexts.telling(told::release);
        PrivacyPage page = new PrivacyPage();
        assertEquals(I18n.t("settings.privacy.clearButton"), page.draw(c).item("privacy.clearLogs").label());
        page.draw(c).press("privacy.clearLogs", "").get();
        logs.clearing().get();
        told.acquire();
        Item working = page.draw(c).item("privacy.clearLogs");
        assertEquals(I18n.t("settings.privacy.clearing"), working.label());
        assertFalse(working.enabled(), "pressed once while it runs");
        logs.letClear();
        told.acquire();
        assertEquals(I18n.t("settings.privacy.cleared"), page.draw(c).item("privacy.clearLogs").label());
    }

    @Test
    void turningUpdateChecksOffTellsTheUpdates() {
        FakeUpdates updates = new FakeUpdates();
        Core.use(updates);
        new PrivacyPage().draw(Contexts.plain()).set("privacy.checkUpdates", "false");
        assertFalse(Core.preferences().checkUpdates());
        assertEquals(1, updates.settingChanges());
    }

    @Test
    void turningUpdateChecksOffTellsTheBridgesReleasesToo() {
        app.unichat.service.FakeBridgeReleases bridges = new app.unichat.service.FakeBridgeReleases();
        Core.use(bridges);
        new PrivacyPage().draw(Contexts.plain()).set("privacy.checkUpdates", "false");
        assertEquals(1, bridges.settingChanges(), "the gear's mark goes with the checks");
    }
}
