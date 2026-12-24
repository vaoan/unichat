package app.unichat.service;

import app.unichat.api.Appearance;
import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.support.I18n;
import app.unichat.support.SystemLook;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/** One window's {@link Appearance}: the person's settings and the computer's, told again after any of them changes. */
final class WindowLook implements Appearance {
    private final SettingsChanges changes;
    private final String window;

    WindowLook(SettingsChanges changes, String window) {
        this.changes = changes;
        this.window = window;
    }

    @Override
    public Look look() {
        Preferences p = Core.preferences();
        return new Look(I18n.locale().getLanguage(), p.theme(), p.accent(), p.fontScale(), p.highContrast(), SystemLook.highContrast(),
                p.readableFont(), p.wideSpacing(), p.reduceMotion(), SystemLook.reducedMotion(), p.strongFocus(), p.compactList(),
                p.showNetworkBadges(), p.alwaysShowMessageActions(), Core.ai().enabled(), p.showInDock());
    }

    @Override
    public void onChanged(@Nullable Consumer<Look> l) {
        changes.listen(window, l == null ? null : () -> l.accept(look()));
    }
}
