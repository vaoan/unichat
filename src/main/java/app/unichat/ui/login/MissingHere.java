package app.unichat.ui.login;

import app.unichat.bridge.SessionFields;
import app.unichat.cloud.Computer;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.ui.chats.Accounts;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What the person has on another computer and not on this one, each with what to do about it: a device network
 * (WhatsApp, Telegram, Signal) is linked here again; Google Messages, one web session at a time, says where it works and
 * when that computer was last seen. A cookie network the vault carries is never here: it signs in by itself, and how
 * that goes is in the sign-in lines above the accounts ({@code SharedSignInLines}). Pure: from the other computers'
 * files ({@code Cloud.computers}) and the accounts here.
 */
public final class MissingHere {
    private MissingHere() {}

    /** What the person can do about an item. */
    public enum Kind {
        /** Linked again here, its own way (a QR, a code). */
        LINK_HERE,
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

    /**
     * The items, once each (by network and account), in the networks' order. Where computers disagree, the one seen
     * last says how it is: an older file saying Google Messages works there is out of date.
     */
    public static List<Item> of(List<Computer> others, List<Account> here) {
        Map<String, Item> items = new LinkedHashMap<>();
        for (Computer c : others.stream().sorted(Comparator.comparing(Computer::seen).reversed()).toList()) {
            for (Computer.Signed s : c.signed()) {
                Network n = Network.fromProtocolId(s.network());
                if (n == null || !n.isBridged() || SessionFields.shared(n.protocolId())) continue; // the vault signs those in
                if (n == Network.GOOGLE_MESSAGES ? isHere(n, here) : isHere(n, s.account(), here)) continue;
                Item item = n == Network.GOOGLE_MESSAGES && s.working()
                    ? new Item(n, s.account(), Kind.GOOGLE_MESSAGES_ELSEWHERE, c.name(), c.seen())
                    : new Item(n, s.account(), Kind.LINK_HERE, null, null);
                items.putIfAbsent(n.name() + "\n" + s.account(), item); // the latest seen computer's line wins
            }
        }
        return items.values().stream()
                .sorted(Comparator.comparing(Item::network).thenComparing(Item::account)).toList();
    }

    /** Whether {@code n} is on this computer at all, in any state but waiting for its login (Google Messages: one at a time). */
    private static boolean isHere(Network n, List<Account> here) {
        return here.stream().anyMatch(a -> a.network() == n && a.status() != AccountStatus.NEEDS_LOGIN);
    }

    /** Whether {@code account} of {@code n} is on this computer: same network and the same label, or the name it has here. */
    private static boolean isHere(Network n, String account, List<Account> here) {
        return here.stream().anyMatch(a -> a.network() == n && a.status() != AccountStatus.NEEDS_LOGIN
                && (a.label().equals(account) || Accounts.name(a).equals(account)));
    }
}
