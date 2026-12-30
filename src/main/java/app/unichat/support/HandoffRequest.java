package app.unichat.support;

import java.time.Instant;

/**
 * One of the person's computers asking another of theirs to let it into a network that can't carry its session
 * (Telegram: each computer is its own device), as the vault carries it: read and written by {@code cloud}, sealed;
 * asked and accepted by {@code matrix}. Its {@link #url} is a live login token for a few seconds: {@link #toString}
 * never shows it.
 *
 * @param id      this ask's own id (random): a computer polls for one ask only until its end
 * @param machine the asking computer (its vault machine id), set by the cloud as it writes
 * @param name    the asking computer's name, set by the cloud as it writes
 * @param network the network's protocol id ({@code telegram})
 * @param to      the computer asked (its vault machine id): no other one acts on it
 * @param url     the login token, as its bridge shows it ({@code tg://login?token=…})
 * @param expires when the token stops working: renewed before that
 * @param until   when the ask ends, answered or not
 */
public record HandoffRequest(String id, String machine, String name, String network, String to, String url, Instant expires,
                             Instant until) {
    /** The one network asked in this way: its bridge can accept another device's login token. */
    public static final String TELEGRAM = "telegram";
    /**
     * A Telegram QR login's URL, as its bridge shows it and its patched bridge accepts it (native/patches/telegram): nothing
     * but {@code tg://login} and its base64url token.
     */
    private static final java.util.regex.Pattern TELEGRAM_TOKEN = java.util.regex.Pattern.compile("tg://login\\?token=[A-Za-z0-9_-]{16,512}");

    /** Whether {@code url} is a login token of {@code network} as asked this way, and nothing else. */
    public static boolean token(String network, String url) {
        return TELEGRAM.equals(network) && TELEGRAM_TOKEN.matcher(url).matches();
    }

    /** The same ask, as written by {@code writer} called {@code writersName}. */
    public HandoffRequest from(String writer, String writersName) {
        return new HandoffRequest(id, writer, writersName, network, to, url, expires, until);
    }

    @Override
    public String toString() {
        return "HandoffRequest[id=" + id + ", machine=" + machine + ", network=" + network + ", to=" + to + ", expires=" + expires
                + ", until=" + until + "]";
    }
}
