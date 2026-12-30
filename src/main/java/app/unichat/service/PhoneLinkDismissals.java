package app.unichat.service;

import app.unichat.api.Preferences;
import app.unichat.model.Network;

/**
 * The phone-link notices ({@link PhoneLinkAlerts}) the person dismissed on this computer: each network's kept with the
 * state the other computers had of it then, so it's said again once that changes. Kept in this machine's own settings
 * (a {@code cloud.} key never travels): another computer still says its own.
 */
public final class PhoneLinkDismissals {
    private static final String PREFIX = "cloud.phoneLink.dismissed.";

    private final Preferences prefs;

    PhoneLinkDismissals(Preferences prefs) {
        this.prefs = prefs;
    }

    /** The setting that keeps {@code n}'s dismissal. */
    public static String key(Network n) {
        return PREFIX + n.protocolId();
    }

    /** Whether {@code m} was dismissed as it is now. */
    boolean hides(PhoneLinkAlerts.Missing m) {
        return m.state().equals(prefs.getString(key(m.network())));
    }

    /** {@code m} is dismissed until its state changes. */
    void dismiss(PhoneLinkAlerts.Missing m) {
        prefs.set(key(m.network()), m.state());
    }
}
