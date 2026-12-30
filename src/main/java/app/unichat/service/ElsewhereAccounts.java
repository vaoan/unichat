package app.unichat.service;

import app.unichat.api.Computer;
import app.unichat.api.VaultView;
import app.unichat.model.Network;

import java.time.Instant;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Each account the person's other computers have, as the computer seen last says it: where computers disagree, an older
 * file is out of date (Google Messages moved, then stopped). Read from their files in the vault ({@code Cloud.computers});
 * every name one plain line ({@link VaultView#label}). Pure.
 */
public final class ElsewhereAccounts {
    private ElsewhereAccounts() {}

    /**
     * One account on another computer.
     *
     * @param account  its label there (one plain line)
     * @param working  whether it works there now
     * @param computer that computer's name (one plain line), {@code machine} its id and {@code seen} when it was last there
     */
    public record Elsewhere(Network network, String account, boolean working, String computer, String machine, Instant seen) {}

    /** Each network's account once, from the computer seen last that has it, in the order read (latest first). */
    public static List<Elsewhere> of(List<Computer> others) {
        Map<String, Elsewhere> out = new LinkedHashMap<>();
        for (Computer c : others.stream().sorted(Comparator.comparing(Computer::seen).reversed()).toList()) {
            for (Computer.Signed s : c.signed()) {
                Network n = Network.fromProtocolId(s.network());
                if (n == null) continue;
                String account = VaultView.label(s.account());
                out.putIfAbsent(n.name() + "\n" + account,
                        new Elsewhere(n, account, s.working(), VaultView.label(c.name()), c.machine(), c.seen()));
            }
        }
        return List.copyOf(out.values());
    }
}
