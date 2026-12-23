package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.support.I18n;
import app.unichat.support.Os;

/** Ajustes → Notificaciones: the desktop's alerts and the downloads'. */
final class NotificationsPage implements PageMaker {
    @Override public String id() { return "notifications"; }

    @Override public String titleKey() { return "settings.nav.notifications"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Preferences s = Core.preferences();
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group(I18n.t("settings.notifications.desktop"));
        f.toggle("notifications.on", I18n.t("settings.nav.notifications"), I18n.t("settings.notifications.help"),
                s.notificationsEnabled(), s::setNotificationsEnabled);
        f.toggle("notifications.preview", I18n.t("settings.notifications.preview"), I18n.t("settings.notifications.previewHelp"),
                s.notificationPreview(), s::setNotificationPreview);
        f.toggle("notifications.sound", I18n.t("settings.notifications.sound"), "", s.notificationSound(), s::setNotificationSound);
        f.toggle("notifications.archived", I18n.t("settings.notifications.archived"), I18n.t("settings.notifications.archivedHelp"),
                s.notifyArchived(), s::setNotifyArchived);
        f.toggle("notifications.tray", I18n.t("settings.notifications.tray"), I18n.t("settings.notifications.trayHelp"),
                s.minimizeToTray(), s::setMinimizeToTray).desktopOnly();
        if (Os.mac()) {
            // The Dock icon is the desktop window's; the global shortcut is the core's tray's, which hears its setting.
            f.toggle("notifications.dock", I18n.t("settings.notifications.dock"), I18n.t("settings.notifications.dockHelp"),
                    s.showInDock(), s::setShowInDock).desktopOnly();
            f.toggle("notifications.shortcut", I18n.t("settings.notifications.globalShortcut"),
                    I18n.t("settings.notifications.globalShortcutHelp"), s.globalShortcut(), s::setGlobalShortcut).desktopOnly();
        }
        f.group(I18n.t("settings.notifications.downloads"));
        f.toggle("notifications.ring", I18n.t("settings.notifications.downloadsRing"), I18n.t("settings.notifications.downloadsRingHelp"),
                s.getBool(Preferences.TRAY_PROGRESS, true), v -> s.setBool(Preferences.TRAY_PROGRESS, v));
        f.toggle("notifications.done", I18n.t("settings.notifications.downloadsDone"), I18n.t("settings.notifications.downloadsDoneHelp"),
                s.getBool(Preferences.NOTIFY_DONE, true), v -> s.setBool(Preferences.NOTIFY_DONE, v));
        return f.done();
    }
}
