package app.unichat.ui.login;

import app.unichat.bridge.SessionFields;
import app.unichat.cloud.Computer;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.ui.chats.Accounts;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the person has on another computer and not on this one, each with what to do about it: a device network
 * (WhatsApp, Telegram, Signal) is linked here again; a cookie network the vault signs in by itself is listed only while
 * it signs in or after it failed; Google Messages, one web session at a time, says where it works and when that computer
 * was last seen. Pure: from the other computers' files ({@code Cloud.computers}), the accounts here and the vault's
 * sign-ins.
 */
public final class MissingHere {
    private MissingHere() {}

    /** What the person can do about an item. */
    public enum Kind {
        /** Linked again here, its own way (a QR, a code). */
        LINK_HERE,
        /** A shared session that failed: that network's login, by hand. */
        SIGN_IN_AGAIN,
        /** A shared session signing in by itself: nothing to do yet. */
        SIGNING_IN,
        /** Google Messages works on another computer: "Traer aquí", behind a warning. */
        GOOGLE_MESSAGES_ELSEWHERE
    }

    /**
     * One thing missing here.
     *
     * @param account  the account as the person knows it (a label, a name; one plain line)
     * @param computer where Google Messages works, for {@link Kind#GOOGLE_MESSAGES_ELSEWHERE}; null otherwise
     * @param seen     when that computer last said it was there; null with no computer
     */
    public record Item(Network network, String account, Kind kind, @Nullable String computer, @Nullable Instant seen) {}

    /** The items, once each (by network and account), in the networks' order. */
    public static List<Item> of(List<Computer> others, List<Account> here, List<SignInOutcome> outcomes) {
        Map<String, Item> items = new LinkedHashMap<>();
        boolean messagesHere = here.stream().anyMatch(a -> a.network() == Network.GOOGLE_MESSAGES && a.status() == AccountStatus.CONNECTED);
        // The latest seen first: Google Messages works where it was last seen working.
        for (Computer c : others.stream().sorted(Comparator.comparing(Computer::seen).reversed()).toList()) {
            for (Computer.Signed s : c.signed()) {
                Network n = Network.fromProtocolId(s.network());
                if (n == null || !n.isBridged() || SessionFields.shared(n.protocolId())) continue; // the vault signs those in
                String key = key(n, s.account());
                if (n == Network.GOOGLE_MESSAGES) {
                    if (messagesHere) continue;
                    Item was = items.get(key);
                    if (s.working() && (was == null || was.kind() != Kind.GOOGLE_MESSAGES_ELSEWHERE)) {
                        items.put(key, new Item(n, s.account(), Kind.GOOGLE_MESSAGES_ELSEWHERE, c.name(), c.seen()));
                    } else {
                        items.putIfAbsent(key, new Item(n, s.account(), Kind.LINK_HERE, null, null));
                    }
                } else if (!isHere(n, s.account(), here)) {
                    items.putIfAbsent(key, new Item(n, s.account(), Kind.LINK_HERE, null, null));
                }
            }
        }
        for (SignInOutcome o : outcomes) {
            @Nullable Kind k = switch (o.state()) {
                case FAILED -> Kind.SIGN_IN_AGAIN;
                case SIGNING_IN -> Kind.SIGNING_IN;
                case SIGNED_IN, NEEDS_PIN -> null; // signed in, or its PIN box is in the sign-in lines above
            };
            if (k != null) items.putIfAbsent(key(o.network(), o.account()), new Item(o.network(), o.shown(), k, null, null));
        }
        return items.values().stream()
                .sorted(Comparator.comparing(Item::network).thenComparing(Item::account)).toList();
    }

    /** Whether {@code account} of {@code n} is on this computer: same network and the same label, or the name it has here. */
    private static boolean isHere(Network n, String account, List<Account> here) {
        return here.stream().anyMatch(a -> a.network() == n && a.status() != AccountStatus.NEEDS_LOGIN
                && (a.label().equals(account) || Accounts.name(a).equals(account)));
    }

    private static String key(Network n, String account) {
        return n.name() + "\n" + account;
    }
}
