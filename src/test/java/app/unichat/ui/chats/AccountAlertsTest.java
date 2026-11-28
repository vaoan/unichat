package app.unichat.ui.chats;

import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;
import app.unichat.Present;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AccountAlertsTest {
    private static final java.util.Set<Network> ALL = java.util.EnumSet.allOf(Network.class);

    private static Account acc(Network n, String label, AccountStatus s) {
        return new Account(n.protocolId() + ":" + label, n, label, s, null);
    }

    /** The disk filled and nothing new arrived for hours with not a word: the top bar says so, before anything else. */
    @Test
    void aFullDiskOrAWriteThatFailedIsSaid() {
        assertNull(AccountAlerts.storageLine(false, false, 50L << 30, false));
        assertEquals("Queda poco espacio en el disco (512.0 MB libres): los mensajes nuevos pueden no llegar hasta que liberes espacio.",
                AccountAlerts.storageLine(false, true, 512L << 20, false));
        assertTrue(Present.of(AccountAlerts.storageLine(false, true, 0, true)).contains("(0 B libres)"), "a full one, failing too: the disk is what to fix");
        assertEquals("El servidor no pudo guardar en el disco; reiniciándolo…", AccountAlerts.storageLine(false, false, 50L << 30, true));
    }

    /** The watchdog stopped the local server before the disk filled: the top bar says so, and what to do. */
    @Test
    void theServerStoppedToProtectItsDataIsSaid() {
        assertEquals("Queda poco espacio en el disco (1.0 GB libres): el servidor local se detuvo para proteger tus datos. "
                + "Libera espacio hasta tener 2.5 GB libres para seguir.", AccountAlerts.storageLine(true, true, 1L << 30, true));
        assertTrue(Present.of(AccountAlerts.storageLine(true, true, 0, false)).contains("(0 B libres)"));
    }

    @Test
    void workingAccountsSayNothing() {
        assertTrue(AccountAlerts.of(List.of(acc(Network.TELEGRAM, "yo", AccountStatus.CONNECTED)), ALL).isEmpty());
    }

    @Test
    void aBridgeNeverSignedInToIsNotAClosedSession() {
        assertTrue(AccountAlerts.of(List.of(acc(Network.X, "X", AccountStatus.NEEDS_LOGIN)), java.util.Set.of()).isEmpty());
    }

    @Test
    void aClosedSessionAsksToRelinkAndComesFirst() {
        List<AccountAlerts.Alert> a = AccountAlerts.of(List.of(
                acc(Network.DISCORD, "yo", AccountStatus.CONNECTING),
                acc(Network.WHATSAPP, "+57", AccountStatus.NEEDS_LOGIN)), ALL);
        assertEquals(2, a.size());
        assertEquals(Network.WHATSAPP, a.get(0).network());
        assertTrue(a.get(0).relink());
        assertTrue(a.get(0).text().startsWith("WhatsApp: se cerró la sesión"));
        assertFalse(a.get(1).relink(), "a drop fixes itself: no button");
        assertTrue(a.get(1).text().contains("Reconectando"));
    }

    @Test
    void oneLinePerNetworkNamingTheBrokenAccount() {
        List<AccountAlerts.Alert> a = AccountAlerts.of(List.of(
                acc(Network.WHATSAPP, "Personal", AccountStatus.CONNECTED),
                acc(Network.WHATSAPP, "Trabajo", AccountStatus.NEEDS_LOGIN)), ALL);
        assertEquals(1, a.size());
        assertTrue(a.get(0).text().startsWith("WhatsApp (Trabajo):"), a.get(0).text());
    }

    @Test
    void whatFixesItselfSharesOneShortLine() {
        List<AccountAlerts.Alert> a = AccountAlerts.of(List.of(
                acc(Network.TELEGRAM, "yo", AccountStatus.CONNECTING),
                acc(Network.DISCORD, "yo", AccountStatus.ERROR)), ALL);
        assertEquals("Reconectando Telegram…", AccountAlerts.recoveringLine(a.subList(0, 1)));
        assertEquals("Reconectando Telegram y Discord…", AccountAlerts.recoveringLine(a));
        assertEquals("Reconectando 3 redes…", AccountAlerts.recoveringLine(AccountAlerts.of(List.of(
                acc(Network.TELEGRAM, "yo", AccountStatus.CONNECTING),
                acc(Network.DISCORD, "yo", AccountStatus.CONNECTING),
                acc(Network.SLACK, "yo", AccountStatus.CONNECTING)), ALL)));
    }

    @Test
    void reconnectingNetworksAreSyncingAtTheTopAndNothingElseIs() {
        List<AccountAlerts.Alert> a = AccountAlerts.of(List.of(
                acc(Network.TELEGRAM, "yo", AccountStatus.CONNECTING),
                acc(Network.DISCORD, "yo", AccountStatus.CONNECTING),
                acc(Network.WHATSAPP, "+57", AccountStatus.NEEDS_LOGIN)), ALL);
        assertEquals("Sincronizando Telegram y Discord…", AccountAlerts.syncingLine(a));
        assertNull(AccountAlerts.syncingLine(AccountAlerts.of(List.of(
                acc(Network.TELEGRAM, "yo", AccountStatus.CONNECTED),
                acc(Network.WHATSAPP, "+57", AccountStatus.NEEDS_LOGIN)), ALL)), "a closed session isn't syncing");
    }
}
