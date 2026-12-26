package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.support.I18n;

/**
 * Settings that came from another computer (the cloud), applied in the core at once: most are read when used, the look
 * reaches every window by itself ({@link app.unichat.api.Appearance}); these the core reads once and applies here.
 */
public final class SettingsAdopted {
    private SettingsAdopted() {}

    public static void apply() {
        updateChecksChanged();
        I18n.use(System.getProperty("unichat.language", Core.preferences().language())); // every window hears it in its look
    }

    /** "Check for updates" changed, here or on another computer: every check hears it (Unichat's, the bridges'). */
    public static void updateChecksChanged() {
        Core.updates().settingChanged();
        Core.bridgeReleases().settingChanged();
    }
}
