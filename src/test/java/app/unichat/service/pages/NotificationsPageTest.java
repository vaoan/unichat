package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Group;
import app.unichat.api.SettingsPages.Item;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Notificaciones, as the core draws it for any window. */
class NotificationsPageTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();

    @BeforeEach
    void prefs() { Core.use(new MemoryPreferences(dir)); }

    @AfterEach
    void back() { Core.use(before); }

    private static Drawn drawn() { return new NotificationsPage().draw(Contexts.plain()); }

    @Test
    void theRowsAreTheJavaWindows() {
        List<Group> groups = drawn().page().groups();
        assertEquals(List.of(I18n.t("settings.notifications.desktop"), I18n.t("settings.notifications.downloads")),
                groups.stream().map(Group::title).toList());
        List<String> desktop = new ArrayList<>(List.of("notifications.on", "notifications.preview", "notifications.sound",
                "notifications.archived", "notifications.tray"));
        if (Os.mac()) desktop.addAll(List.of("notifications.dock", "notifications.shortcut"));
        assertEquals(desktop, groups.get(0).items().stream().map(Item::id).toList());
        assertEquals(List.of("notifications.ring", "notifications.done"), groups.get(1).items().stream().map(Item::id).toList());
        assertEquals(I18n.t("settings.notifications.preview"), drawn().item("notifications.preview").label());
    }

    @Test
    void eachRowWritesItsPreference() {
        Drawn d = drawn();
        d.set("notifications.ring", "false");
        d.set("notifications.preview", "false");
        d.set("notifications.archived", "true");
        Preferences p = Core.preferences();
        assertFalse(p.getBool(Preferences.TRAY_PROGRESS, true));
        assertFalse(p.notificationPreview());
        assertTrue(p.notifyArchived());
        assertEquals("true", drawn().item("notifications.archived").value());
    }

    @Test
    void closingToTheTraySaysItIsTheDesktopWindows() {
        Item tray = drawn().item("notifications.tray");
        assertTrue(tray.help().endsWith(I18n.t("settings.desktopOnly")), tray.help());
        assertTrue(tray.enabled());
    }
}
