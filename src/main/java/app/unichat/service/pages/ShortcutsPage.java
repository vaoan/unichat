package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.Keys;
import app.unichat.support.I18n;

/**
 * Ajustes → Atajos: the core's keys ({@link Keys#table}) as a table, named as this computer names its keys: the same
 * list every window's keys are read from, so the page never says a key that does something else.
 */
final class ShortcutsPage implements PageMaker {
    @Override public String id() { return "shortcuts"; }

    @Override public String titleKey() { return "settings.nav.shortcuts"; }

    @Override public boolean listed() { return true; }

    @Override
    public Drawn draw(Context c) {
        Form f = new Form(id(), I18n.t(titleKey()));
        f.group("");
        for (Keys.Row r : Core.keys().table()) f.keys(r.keys(), r.what());
        return f.done();
    }
}
