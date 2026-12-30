package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.api.Computer;
import app.unichat.api.VaultView;
import app.unichat.model.Account;
import app.unichat.model.Network;
import app.unichat.support.Hashes;
import app.unichat.support.I18n;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * The networks linked as a device with the phone (WhatsApp, Signal, Google Messages), which the vault can't carry,
 * signed in on another computer of the person's and not on this one: a line each at the list's foot, naming the network
 * and that computer, whose fix opens the network's sign-in at its QR code. Pure: from the other computers' files
 * ({@code Cloud.computers}, the last round's) and the accounts here.
 */
public final class PhoneLinkAlerts {
    /** The flow a phone-link notice's fix starts at once: the code the phone scans. */
    static final String QR_FLOW = "qr";

    private PhoneLinkAlerts() {}

    /**
     * One network signed in elsewhere and not here.
     *
     * @param computer the computer seen last that has it working (one plain line)
     * @param state    what the other computers have of it (which account on which computer), hashed: a dismissal holds
     *                 until it changes, and no label is kept in the clear
     */
    public record Missing(Network network, String computer, String state) {}

    /** Whether {@code n}'s link needs the phone, so it never travels in the vault and each computer links it itself. */
    static boolean linksWithPhone(Network n) {
        return switch (n) {
            case WHATSAPP, SIGNAL, GOOGLE_MESSAGES -> true;
            default -> false;
        };
    }

    /** The phone networks working on {@code others} and not signed in {@code here}, in the networks' order. */
    static List<Missing> missing(List<Computer> others, List<Account> here) {
        List<Computer> latestFirst = others.stream().sorted(Comparator.comparing(Computer::seen).reversed()).toList();
        List<Missing> out = new ArrayList<>();
        for (Network n : Network.values()) {
            if (!linksWithPhone(n) || !Accounts.of(here, n).isEmpty()) continue;
            String where = null;
            List<String> there = new ArrayList<>();
            for (Computer c : latestFirst) {
                for (Computer.Signed s : c.signed()) {
                    if (Network.fromProtocolId(s.network()) != n) continue;
                    there.add(c.machine() + "\n" + s.account());
                    if (s.working() && where == null) where = VaultView.label(c.name());
                }
            }
            if (where == null) continue; // nowhere working: nothing signed in there to bring here
            there.sort(null);
            out.add(new Missing(n, where, Hashes.sha256(String.join("\u0000", there))));
        }
        return out;
    }

    /** The line at the list's foot for each of {@code missing}: its fix links it here, its cross dismisses it. */
    static List<Bars.AccountAlert> foot(List<Missing> missing) {
        List<Bars.AccountAlert> out = new ArrayList<>();
        for (Missing m : missing) {
            String network = m.network().displayName();
            String detail = I18n.t("alerts.phoneLinkDetail", network, m.computer());
            // Google Messages works on one computer at a time: linked here, it stops there.
            if (m.network() == Network.GOOGLE_MESSAGES) detail += " " + I18n.t("missingHere.bringWarning", m.computer());
            out.add(new Bars.AccountAlert(m.network(), I18n.t("alerts.phoneLink", network, m.computer()), detail,
                    I18n.t("missingHere.linkHere"), I18n.t("alerts.phoneLinkA11y", network), I18n.t("alerts.phoneLinkDismiss", network)));
        }
        return out;
    }
}
