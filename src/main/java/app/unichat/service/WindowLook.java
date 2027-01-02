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
                p.showNetworkBadges(), p.alwaysShowMessageActions(), Core.ai().enabled(), p.showInDock(), p.suggestStickers());
    }

    /**
     * Only a look that differs from the one told before, the first time from the one there as the window began listening:
     * any preference changing (the sync writing a chat's, a size of the cache, auto-save naming a folder) told the window
     * its look again, and the Java window drew itself whole while nothing had changed (the first change after listening
     * too: it found nothing told before, CaptureUiTest's row drawn again under its pointer).
     */
    @Override
    public void onChanged(@Nullable Consumer<Look> l) {
        if (l == null) {
            changes.listen(window, null);
            return;
        }
        java.util.concurrent.atomic.AtomicReference<Look> told = new java.util.concurrent.atomic.AtomicReference<>(look());
        changes.listen(window, () -> {
            Look now = look();
            if (!now.equals(told.getAndSet(now))) l.accept(now);
        });
    }
}
