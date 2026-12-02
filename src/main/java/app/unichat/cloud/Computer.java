package app.unichat.cloud;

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
     * knows it (a phone, a username: never a secret) and whether it works there now.
     */
    public record Signed(String network, String account, boolean working) {}
}
