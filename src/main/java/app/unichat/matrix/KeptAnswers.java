package app.unichat.matrix;

import app.unichat.settings.KeptSecrets;
import app.unichat.settings.KeptSecrets.Kind;
import app.unichat.support.Hashes;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.time.InstantSource;

/**
 * What only the person knows that a login asks for (X Chat's PIN, Telegram's two-step password), kept in the vault once
 * its network took it ({@link KeptSecrets}) and answered by itself only from there: never one refused here (its hash,
 * kept across launches in a machine-only setting, so a computer that brings the same one back with a newer date can't
 * make it be sent again), and a refusal of the kept one marked so every computer drops it. Nothing here logs or shows
 * a value.
 */
final class KeptAnswers {
    /** The hash of the last one refused here, by account (PINs under {@code bridge/account} as they always were). */
    private final SettingMap refused = new SettingMap(SharedSession.REFUSED_PINS);
    private final InstantSource clock;

    KeptAnswers(InstantSource clock) {
        this.clock = clock;
    }

    /** What is kept for the account and may be sent by itself; null when none, or it was refused here. */
    @Nullable String toSend(Kind kind, String bridge, String account) {
        String kept = KeptSecrets.get(kind, bridge, account);
        return kept == null || hash(kind, bridge, account, kept).equals(refused.get(key(kind, bridge, account))) ? null : kept;
    }

    /** {@code value}, which its network took, kept with the vault's secrets: the person's other computers answer with it. */
    void took(Kind kind, String bridge, String account, String value) {
        refused.remove(key(kind, bridge, account));
        KeptSecrets.keep(kind, bridge, account, value, clock.instant());
    }

    /**
     * {@code value} its network refused: never sent by itself again here, and on every computer when it was the kept
     * one (marked refused, newer than it, so no computer that still has it brings it back).
     */
    void refused(Kind kind, String bridge, String account, String value) {
        refusedHere(kind, bridge, account, value);
        if (value.equals(KeptSecrets.get(kind, bridge, account))) KeptSecrets.refuse(kind, bridge, account, clock.instant());
    }

    /**
     * {@code value} refused when sent by itself where its account can't be known yet (Telegram's password step comes
     * before the login says whose it is): never sent by itself again here, the vault's copy left as it is, so a login
     * of another account can't make every computer drop it. The person's own typing replaces it ({@link #took}).
     */
    void refusedHere(Kind kind, String bridge, String account, String value) {
        refused.put(key(kind, bridge, account), hash(kind, bridge, account, value));
    }

    private static String key(Kind kind, String bridge, String account) {
        String account2 = bridge + "/" + account;
        return kind == Kind.PIN ? account2 : kind.name().toLowerCase(java.util.Locale.ROOT) + ":" + account2;
    }

    private static String hash(Kind kind, String bridge, String account, String value) {
        return Hashes.sha256(key(kind, bridge, account) + ":" + value);
    }
}
