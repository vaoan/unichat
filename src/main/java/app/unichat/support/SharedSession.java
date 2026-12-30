package app.unichat.support;

import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * One network's login on one computer, as the vault carries it to the person's other computers: read by {@code server},
 * sealed by {@code cloud}, signed in again by {@code matrix}. Its values are live secrets: {@link #toString} names the
 * fields, never what they hold.
 *
 * @param bridge  the bridge's id ({@code instagram}, {@code discord}...)
 * @param account the login's id at the bridge ({@code user_login.id}; Discord's user id)
 * @param at      when this was read or removed
 * @param gone    the account was removed (a tombstone), so no computer signs it in again
 * @param fields  login step field id → value; empty when the login isn't working or its values can't be submitted
 */
public record SharedSession(String bridge, String account, Instant at, boolean gone, Map<String, String> fields) {
    /**
     * The machine-only setting where the values a bridge refused are kept by key and hash ({@code matrix}), forgotten with
     * the rest of the sessions here ({@code cloud}).
     */
    public static final String REFUSED = "cloud.sessions.refused";
    /** The machine-only setting with when each account's working values here were last replaced by the vault's. */
    public static final String REPLACED = "cloud.sessions.replaced";
    /** The kept PINs a network refused on this computer (machine-only): a hash by account, never submitted again. */
    public static final String REFUSED_PINS = "cloud.sessions.pinsRefused";

    public SharedSession { // lgtm[java/internal-representation-exposure] fields is Map.copyOf, unmodifiable: nothing outside can change it through the accessor
        fields = Map.copyOf(fields);
    }

    /** A removed account: no values, only that it's gone. */
    public static SharedSession gone(String bridge, String account, Instant at) {
        return new SharedSession(bridge, account, at, true, Map.of());
    }

    /** Which login this is, the same on every computer. */
    public String key() {
        return bridge + "/" + account;
    }

    /** Whether the values changed, without keeping them: SHA-256 of the fields in name order, each length-prefixed. */
    public String valuesHash() {
        StringBuilder all = new StringBuilder();
        new TreeMap<>(fields).forEach((k, v) -> all.append(k.length()).append(':').append(k).append(v.length()).append(':').append(v));
        return Hashes.sha256(all.toString());
    }

    @Override
    public String toString() {
        return "SharedSession[bridge=" + bridge + ", account=" + account + ", at=" + at + ", gone=" + gone
                + ", fields=" + new TreeMap<>(fields).keySet() + "]";
    }
}
