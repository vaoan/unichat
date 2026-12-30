package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.api.Computer;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A network linked with the phone, signed in on another computer and not here: said at the list's foot, by the core. */
class PhoneLinkAlertsTest {
    private static final Instant EARLIER = Instant.parse("2026-12-29T10:00:00Z");
    private static final Instant LATER = Instant.parse("2026-12-30T10:00:00Z");

    private static Computer computer(String machine, String name, Instant seen, Computer.Signed... signed) {
        return new Computer(machine, name, seen, List.of(signed));
    }

    private static Computer.Signed on(Network n, String account) {
        return new Computer.Signed(n.protocolId(), account, true);
    }

    private static Account here(Network n, AccountStatus s) {
        return new Account(n.protocolId() + ":1", n, "Personal", s, null);
    }

    @Test
    void whatsAppOnAnotherComputerAndNotHereIsSaidNamingBothWithItsFixAndItsDismiss() {
        List<PhoneLinkAlerts.Missing> missing = PhoneLinkAlerts.missing(
                List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 300"))), List.of());
        assertEquals(1, missing.size(), "one: " + missing);
        assertEquals(Network.WHATSAPP, missing.getFirst().network());
        assertEquals("Escritorio", missing.getFirst().computer());

        Bars.AccountAlert a = PhoneLinkAlerts.foot(missing).getFirst();
        assertEquals(Network.WHATSAPP, a.network());
        assertEquals(I18n.t("alerts.phoneLink", "WhatsApp", "Escritorio"), a.line());
        assertEquals(I18n.t("alerts.phoneLinkDetail", "WhatsApp", "Escritorio"), a.detail());
        assertEquals(I18n.t("missingHere.linkHere"), a.fix());
        assertEquals(I18n.t("alerts.phoneLinkA11y", "WhatsApp"), a.fixA11y());
        assertEquals(I18n.t("alerts.phoneLinkDismiss", "WhatsApp"), a.dismiss(), "the person can dismiss it");
    }

    @Test
    void theTextsAreInBothLanguages() {
        String was = I18n.locale().toLanguageTag();
        try {
            I18n.use("en");
            assertEquals("WhatsApp is on Escritorio but not here — scan the code with your phone to link it",
                    I18n.t("alerts.phoneLink", "WhatsApp", "Escritorio"));
            I18n.use("es");
            assertEquals("WhatsApp está en Escritorio pero no aquí — escanea el código con tu teléfono para vincularlo",
                    I18n.t("alerts.phoneLink", "WhatsApp", "Escritorio"));
        } finally {
            I18n.use(was);
        }
    }

    @Test
    void signalAndGoogleMessagesTooAndGoogleMessagesWarnsItStopsThere() {
        List<Bars.AccountAlert> foot = PhoneLinkAlerts.foot(PhoneLinkAlerts.missing(List.of(computer("m1", "Portátil", LATER,
                on(Network.GOOGLE_MESSAGES, "Pixel"), on(Network.SIGNAL, "+57 311"))), List.of()));
        assertEquals(List.of(Network.SIGNAL, Network.GOOGLE_MESSAGES), foot.stream().map(Bars.AccountAlert::network).toList(),
                "in the networks' order");
        assertEquals(I18n.t("alerts.phoneLinkDetail", "Signal", "Portátil"), foot.getFirst().detail());
        Bars.AccountAlert google = foot.getLast();
        assertEquals(I18n.t("alerts.phoneLinkMoves", "Google Messages", "Portátil"), google.line(), "it says it stops there");
        assertEquals(I18n.t("alerts.phoneLinkDetail", "Google Messages", "Portátil") + " "
                + I18n.t("missingHere.bringWarning", "Portátil"), google.detail(), "one computer at a time");
        assertEquals(I18n.t("missingHere.bringHere"), google.fix());
        assertEquals(I18n.t("missingHere.bringSureA11y", "Google Messages", "Portátil"), google.fixA11y(), "the button says it too");
    }

    @Test
    void aNetworkSignedInHereIsNeverSaid() {
        List<Computer> others = List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 300")));
        assertEquals(List.of(), PhoneLinkAlerts.missing(others, List.of(here(Network.WHATSAPP, AccountStatus.CONNECTED))));
        assertEquals(List.of(), PhoneLinkAlerts.missing(others, List.of(here(Network.WHATSAPP, AccountStatus.CONNECTING))),
                "reconnecting here is still here");
        assertEquals(1, PhoneLinkAlerts.missing(others, List.of(here(Network.WHATSAPP, AccountStatus.NEEDS_LOGIN))).size(),
                "a bridge waiting for its login is not signed in");
    }

    @Test
    void networksTheVaultCarriesAreNeverSaid() {
        List<Network> carried = Arrays.stream(Network.values()).filter(n -> !n.linksWithPhone()).toList();
        assertEquals(List.of(Network.TELEGRAM, Network.INSTAGRAM, Network.MESSENGER, Network.DISCORD, Network.SLACK, Network.X,
                Network.LINKEDIN, Network.MATRIX), carried);
        Computer.Signed[] all = carried.stream().map(n -> on(n, "me")).toArray(Computer.Signed[]::new);
        assertEquals(List.of(), PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER, all)), List.of()));
        assertEquals(List.of(), PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER,
                new Computer.Signed("unknown", "me", true))), List.of()), "a network we don't know");
    }

    @Test
    void anAccountNotWorkingThereIsNotSignedInThere() {
        assertEquals(List.of(), PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER,
                new Computer.Signed("whatsapp", "+57 300", false))), List.of()));
    }

    @Test
    void theComputerSeenLastIsNamedAndItsNameIsOnePlainLine() {
        List<PhoneLinkAlerts.Missing> missing = PhoneLinkAlerts.missing(List.of(
                computer("old", "Viejo", EARLIER, on(Network.WHATSAPP, "+57 300")),
                computer("new", "Nuevo\nlínea\u202E", LATER, on(Network.WHATSAPP, "+57 300"))), List.of());
        assertEquals(1, missing.size(), "one line per network: " + missing);
        assertEquals("Nuevo línea", missing.getFirst().computer().strip(), "VaultView.label: one plain line");
        assertFalse(missing.getFirst().computer().contains("\n"));
    }

    /** Google Messages moved to Nuevo, then stopped there: Viejo's older file saying it works is out of date. */
    @Test
    void theComputerSeenLastDecidesOverAnOlderFile() {
        assertEquals(List.of(), PhoneLinkAlerts.missing(List.of(
                computer("old", "Viejo", EARLIER, on(Network.GOOGLE_MESSAGES, "Pixel")),
                computer("new", "Nuevo", LATER, new Computer.Signed("gmessages", "Pixel", false))), List.of()));
    }

    @Test
    void theStateChangesWithWhatIsThereAndKeepsNoLabelInTheClear() {
        List<Computer> one = List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 300")));
        String state = PhoneLinkAlerts.missing(one, List.of()).getFirst().state();
        assertFalse(state.contains("300") || state.contains("m1"), "a hash, never the account: " + state);
        assertEquals(state, PhoneLinkAlerts.missing(List.of(computer("m1", "Renamed", EARLIER, on(Network.WHATSAPP, "+57 300"))),
                List.of()).getFirst().state(), "a new name or a later seen is the same state");
        assertNotEquals(state, PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 999"))),
                List.of()).getFirst().state(), "another account there");
        assertNotEquals(state, PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 300")),
                computer("m2", "Portátil", EARLIER, on(Network.WHATSAPP, "+57 311"))), List.of()).getFirst().state(),
                "one more account, on another computer");
        assertNotEquals(state, PhoneLinkAlerts.missing(List.of(computer("m1", "Escritorio", LATER, on(Network.WHATSAPP, "+57 300")),
                computer("m2", "Portátil", EARLIER, new Computer.Signed("whatsapp", "+57 1", false))), List.of()).getFirst().state(),
                "whether one works there is its state too");
        assertTrue(state.length() >= 32);
    }
}
