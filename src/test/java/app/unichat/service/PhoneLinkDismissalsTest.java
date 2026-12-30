package app.unichat.service;

import app.unichat.api.MemoryPreferences;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A phone-link notice dismissed stays gone until that network's state on the other computers changes, on this machine. */
class PhoneLinkDismissalsTest {
    private final MemoryPreferences prefs = new MemoryPreferences();
    private final PhoneLinkDismissals dismissals = new PhoneLinkDismissals(prefs);

    private static PhoneLinkAlerts.Missing missing(Network n, String state) {
        return new PhoneLinkAlerts.Missing(n, "Escritorio", state);
    }

    @Test
    void dismissedItStaysGoneUntilTheStateThereChanges() {
        assertFalse(dismissals.hides(missing(Network.WHATSAPP, "a")), "nothing dismissed yet");
        dismissals.dismiss(missing(Network.WHATSAPP, "a"));
        assertTrue(dismissals.hides(missing(Network.WHATSAPP, "a")));
        assertFalse(dismissals.hides(missing(Network.WHATSAPP, "b")), "its state there changed: said again");
        assertFalse(dismissals.hides(missing(Network.SIGNAL, "a")), "per network");
    }

    @Test
    void itIsKeptInTheMachinesOwnSettings() {
        dismissals.dismiss(missing(Network.GOOGLE_MESSAGES, "a"));
        String key = PhoneLinkDismissals.key(Network.GOOGLE_MESSAGES);
        assertEquals("a", prefs.getString(key));
        assertTrue(key.startsWith("cloud."), "a cloud.* key stays on this machine (Settings.staysOnThisMachine): " + key);
        assertTrue(new PhoneLinkDismissals(prefs).hides(missing(Network.GOOGLE_MESSAGES, "a")), "read again from the settings");
    }
}
