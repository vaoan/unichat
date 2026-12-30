package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.api.Computer;
import app.unichat.model.Account;
import app.unichat.model.Network;
import app.unichat.support.Hashes;
import app.unichat.support.I18n;

import java.util.ArrayList;
import java.util.List;

/**
 * The networks linked with the phone ({@link Network#linksWithPhone}: WhatsApp, Signal, Google Messages), which the vault
 * can't carry, working on another computer of the person's and not signed in on this one: a line each at the list's
 * foot, naming the network and that computer, whose fix opens the network's sign-in at its QR code. Google Messages
 * works on one computer at a time, so its line and its button say that linking it here stops it there. Pure: from the
 * other computers' files ({@link ElsewhereAccounts}, the latest seen deciding) and the accounts here.
 */
public final class PhoneLinkAlerts {
    /** The flow a phone-link notice's fix starts at once: the code the phone scans. */
    static final String QR_FLOW = "qr";

    private PhoneLinkAlerts() {}

    /**
     * One network signed in elsewhere and not here.
     *
     * @param computer the computer seen last that has it working (one plain line)
     * @param state    what the other computers have of it (each account, where, and whether it works), hashed: a
     *                 dismissal holds until it changes, and no label is kept in the clear
     */
    public record Missing(Network network, String computer, String state) {}

    /** The phone networks working on {@code others} and not signed in {@code here}, in the networks' order. */
    static List<Missing> missing(List<Computer> others, List<Account> here) {
        List<ElsewhereAccounts.Elsewhere> elsewhere = ElsewhereAccounts.of(others);
        List<Missing> out = new ArrayList<>();
        for (Network n : Network.values()) {
            if (!n.linksWithPhone() || !Accounts.of(here, n).isEmpty()) continue;
            String where = null;
            List<String> there = new ArrayList<>();
            for (ElsewhereAccounts.Elsewhere e : elsewhere) { // latest seen first
                if (e.network() != n) continue;
                there.add(e.machine() + "\n" + e.account() + "\n" + e.working());
                if (e.working() && where == null) where = e.computer();
            }
            if (where == null) continue; // working nowhere: nothing signed in there to bring here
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
            String dismiss = I18n.t("alerts.phoneLinkDismiss", network);
            if (m.network() == Network.GOOGLE_MESSAGES) { // one computer at a time: linked here, it stops there
                out.add(new Bars.AccountAlert(m.network(), I18n.t("alerts.phoneLinkMoves", network, m.computer()),
                        detail + " " + I18n.t("missingHere.bringWarning", m.computer()), I18n.t("missingHere.bringHere"),
                        I18n.t("missingHere.bringSureA11y", network, m.computer()), dismiss));
            } else {
                out.add(new Bars.AccountAlert(m.network(), I18n.t("alerts.phoneLink", network, m.computer()), detail,
                        I18n.t("missingHere.linkHere"), I18n.t("alerts.phoneLinkA11y", network), dismiss));
            }
        }
        return out;
    }
}
