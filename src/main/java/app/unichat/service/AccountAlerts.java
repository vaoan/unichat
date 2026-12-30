package app.unichat.service;

import app.unichat.api.Bars;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * The accounts that aren't working, said plainly for the strip above the chat list: one line per network, the
 * worst account first. Pure, tested.
 */
public final class AccountAlerts {
    private AccountAlerts() {}

    /**
     * One account that needs attention.
     *
     * @param who     the network, and the account when it has several
     * @param text    the whole explanation (tooltip, screen readers)
     * @param relink  only a new login fixes it (button shown); otherwise Unichat is recovering it by itself
     * @param syncing the account is reconnecting to its network, so its chats are still catching up (top bar)
     */
    public record Alert(Network network, String who, String text, boolean relink, boolean syncing) {}

    /**
     * The accounts that need attention, one alert each.
     *
     * @param inUse networks with chats: a closed session only matters there (a bridge installed but never signed
     *              in to also reads as "needs login", and that's not news)
     */
    public static List<Alert> of(List<Account> accounts, java.util.Set<Network> inUse) {
        List<Alert> out = new ArrayList<>();
        for (Network n : Network.values()) {
            List<Account> mine = accounts.stream()
                    .filter(a -> a.network() == n && (a.status() != AccountStatus.NEEDS_LOGIN || inUse.contains(n))).toList();
            boolean many = mine.size() > 1;
            Account worst = null;
            for (Account a : mine) if (rank(a.status()) > (worst == null ? 0 : rank(worst.status()))) worst = a;
            if (worst == null) continue;
            String who = n.displayName() + (many ? " (" + worst.label() + ")" : "");
            switch (worst.status()) {
                case NEEDS_LOGIN -> out.add(new Alert(n, who, I18n.t("alerts.needsLogin", who), true, false));
                case ERROR -> out.add(new Alert(n, who, I18n.t("alerts.error", who), false, false));
                case CONNECTING -> out.add(new Alert(n, who, I18n.t("alerts.offline", who), false, true));
                default -> { }
            }
        }
        out.sort((a, b) -> Boolean.compare(b.relink(), a.relink()));
        return out;
    }

    /**
     * The lines at the list's foot for {@code alerts}, reconnecting left out (the banner says it): one for each account
     * only a new sign-in fixes, with its button, then one quiet line for all that fix themselves, named after the first.
     */
    public static List<Bars.AccountAlert> foot(List<Alert> alerts) {
        List<Bars.AccountAlert> out = new ArrayList<>();
        List<Alert> recovering = new ArrayList<>();
        for (Alert a : alerts) {
            if (a.syncing()) continue;
            if (a.relink()) {
                out.add(new Bars.AccountAlert(a.network(), I18n.t("alerts.sessionClosed", a.who()), a.text(), I18n.t("alerts.link"),
                        I18n.t("alerts.relinkA11y", a.network().displayName())));
            } else {
                recovering.add(a);
            }
        }
        if (!recovering.isEmpty()) {
            out.add(new Bars.AccountAlert(recovering.getFirst().network(), recoveringLine(recovering),
                    String.join("\n", recovering.stream().map(Alert::text).toList()), "", ""));
        }
        return out;
    }

    /**
     * A line at the list's foot for each account signed in by itself that waits for what only the person can type (X
     * Chat's PIN, Telegram's two-step password: {@link SignInOutcome.State#waitsForThePerson}), whose fix opens where it's
     * typed ({@link WindowBars#fixAlert}): nothing else says it, and the account isn't listed meanwhile. Its detail is the
     * state, and its reason where the state says one ({@link SignInOutcome.State#goesToItsSignIn}), as the notice does.
     */
    public static List<Bars.AccountAlert> waitingForThePerson(List<SignInOutcome> outcomes) {
        List<Bars.AccountAlert> out = new ArrayList<>();
        for (SignInOutcome o : outcomes) {
            if (!o.state().waitsForThePerson()) continue;
            String who = o.network().displayName();
            String state = SignInTexts.state(o);
            String why = o.state().goesToItsSignIn() ? o.why() : null;
            String detail = why == null ? state : state + ": " + why;
            out.add(o.state() == SignInOutcome.State.NEEDS_PIN
                    ? new Bars.AccountAlert(o.network(), I18n.t("alerts.needsPin", who), detail, I18n.t("alerts.typePin"), I18n.t("alerts.typePinA11y", who))
                    : new Bars.AccountAlert(o.network(), I18n.t("alerts.needsPassword", who), detail, I18n.t("alerts.typePassword"),
                            I18n.t("alerts.typePasswordA11y", who)));
        }
        return out;
    }

    /** One short line for everything that's fixing itself: its size mustn't grow with the number of networks. */
    public static String recoveringLine(List<Alert> recovering) {
        return line(recovering, "alerts.reconnecting");
    }

    /** "Sincronizando Telegram y Discord…" while those reconnect, for the top bar; null when every network is up to date. */
    public static @Nullable String syncingLine(List<Alert> alerts) {
        List<Alert> syncing = alerts.stream().filter(Alert::syncing).toList();
        return syncing.isEmpty() ? null : line(syncing, "main.syncingNetworks");
    }

    /**
     * The top bar's line about the disk, null when it's fine: the local server stopped to keep its data safe, low on room
     * (what to fix, whatever failed) or a process of the server that couldn't write (being started over).
     */
    public static @Nullable String storageLine(boolean serverStopped, boolean low, long free, boolean failing) {
        if (serverStopped) return app.unichat.support.Storage.serverStoppedText(free);
        if (low) return app.unichat.support.Storage.lowText(free);
        return failing ? I18n.t("main.diskFailing") : null;
    }

    private static String line(List<Alert> alerts, String key) {
        List<String> names = alerts.stream().map(Alert::who).toList();
        return switch (names.size()) {
            case 1 -> I18n.t(key + ".one", names.get(0));
            case 2 -> I18n.t(key + ".two", names.get(0), names.get(1));
            default -> I18n.t(key + ".many", names.size());
        };
    }

    /** How bad, for picking the account a network's line talks about; 0 = fine. */
    private static int rank(AccountStatus s) {
        return switch (s) {
            case NEEDS_LOGIN -> 3;
            case ERROR -> 2;
            case CONNECTING -> 1;
            default -> 0;
        };
    }
}
