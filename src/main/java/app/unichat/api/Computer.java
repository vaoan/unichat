package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.util.List;

/**
 * One of the person's computers as its file in the vault says ({@link Computers}): its machine id, its name, when it
 * last said it was there, and what is signed in on it. Read from the account: every text is one plain line
 * ({@link VaultView#label}), shown as text only.
 */
public record Computer(String machine, String name, Instant seen, List<Signed> signed) {
    public Computer {
        signed = List.copyOf(signed);
    }

    /**
     * An account signed in on that computer: its network's protocol id ({@code gmessages}), its label as the person
     * knows it (a phone, a username: never a secret), whether it works there now, and its login's id at the bridge
     * where another computer checks it got the same account (Telegram's, let in from there: {@code matrix/TelegramAsk});
     * null for every other.
     */
    public record Signed(String network, String account, boolean working, @Nullable String id) {
        public Signed(String network, String account, boolean working) {
            this(network, account, working, null);
        }
    }
}
