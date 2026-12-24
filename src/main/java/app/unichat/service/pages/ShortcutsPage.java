package app.unichat.service.pages;

import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.Os;

/** Ajustes → Atajos: a table of the keys and what they do, named as this computer names its keys. */
final class ShortcutsPage implements PageMaker {
    @Override public String id() { return "shortcuts"; }

    @Override public String titleKey() { return "settings.nav.shortcuts"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group("");
        f.keys(KeyNames.key("K"), I18n.t("settings.shortcuts.searchChats"));
        f.keys(KeyNames.key("L"), I18n.t("settings.shortcuts.composer"));
        f.keys("F6 / Shift+F6", I18n.t("settings.shortcuts.jumpZones"));
        f.keys(I18n.t("settings.shortcuts.walkKeys"), I18n.t("settings.shortcuts.walk"));
        f.keys(I18n.t("settings.shortcuts.actionKeys"), I18n.t("settings.shortcuts.actions"));
        f.keys(I18n.t("settings.shortcuts.reactKeys"), I18n.t("settings.shortcuts.react"));
        f.keys(KeyNames.zoomKeys(), I18n.t("settings.shortcuts.zoom"));
        f.keys("Alt+↑ / Alt+↓", I18n.t("settings.shortcuts.prevNext"));
        f.keys("Alt+Shift+↑ / ↓", I18n.t("settings.shortcuts.prevNextUnread"));
        f.keys(KeyNames.key("E"), I18n.t("settings.shortcuts.archive"));
        f.keys(KeyNames.key("Shift+U"), I18n.t("settings.shortcuts.markRead"));
        f.keys(KeyNames.key("1") + " … " + KeyNames.key("4"), I18n.t("settings.shortcuts.filters"));
        f.keys(KeyNames.key("Shift+I"), I18n.t("settings.shortcuts.info"));
        f.keys(KeyNames.key(","), I18n.t("settings.shortcuts.settings"));
        f.keys(KeyNames.key("I"), I18n.t("settings.shortcuts.aiDraft"));
        f.keys(KeyNames.key("O"), I18n.t("settings.shortcuts.aiFix"));
        f.keys(I18n.t("settings.shortcuts.selectKeys"), I18n.t("settings.shortcuts.select"));
        f.keys(I18n.t("settings.shortcuts.editLastKeys"), I18n.t("settings.shortcuts.editLast"));
        f.keys("Esc", I18n.t("settings.shortcuts.cancel"));
        f.keys("Esc", I18n.t("settings.shortcuts.clearSearch"));
        f.keys(I18n.t("settings.shortcuts.doubleClickKeys"), I18n.t("settings.shortcuts.doubleClick"));
        if (Os.mac()) f.keys("⌃⌥U", I18n.t("settings.shortcuts.bringFront"));
        return f.done();
    }
}
