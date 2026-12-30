package app.unichat.settings;

import app.unichat.settings.KeptSecrets.Kind;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * One way to keep what only the person knows and their network took (X Chat's PIN, Telegram's two-step password) with
 * the vault's secrets: each kind under its own key, in its own shape, the newer winning between computers, a refusal
 * kept as one. A password travels encoded (spaces and any letter in it), capped in length, never with a line break.
 */
class KeptSecretsTest {
    private static final Instant AT = Instant.parse("2026-12-30T10:00:00Z");
    private static final String KEY = "password.telegram.777";

    @BeforeEach
    void vaultHeld() {
        Settings.get().set(KeptSecrets.VAULT_HELD, "v1");
    }

    @AfterEach
    void clean() {
        Settings.get().set(KEY, null);
        Settings.get().set("pin.twitter.99", null);
        Settings.get().set(KeptSecrets.VAULT_HELD, null);
    }

    /** A password exists for the vault alone: without one held here it's never written (a PIN is, as it always was). */
    @Test
    void withoutAVaultHereNoPasswordIsWritten() {
        Settings.get().set(KeptSecrets.VAULT_HELD, null);
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "correct horse", Instant.parse("2026-12-30T17:00:00Z"));
        assertNull(Settings.get().getString(KEY));
        KeptSecrets.keep(Kind.PIN, "twitter", "99", "1234", Instant.parse("2026-12-30T17:00:00Z"));
        assertEquals("1234", KeptSecrets.get(Kind.PIN, "twitter", "99"));
    }

    /** A made-up password, built at run time. */
    private static String password() {
        return String.join(" ", "correct", "horse", "ñandú") + "=refused";
    }

    @Test
    void aPasswordIsKeptUnderItsOwnKeyAndReadBackAsTyped() {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), AT);
        assertEquals(password(), KeptSecrets.get(Kind.PASSWORD, "telegram", "777"));
        assertTrue(Settings.get().vaultSecrets().containsKey(KEY), Settings.get().vaultSecrets().keySet().toString());
        assertFalse(String.valueOf(Settings.get().vaultSecrets().get(KEY)).contains("horse"), "never in plain, even in the machine-only settings");
        assertFalse(Settings.get().portable().containsKey(KEY), "never in the settings that travel in the clear part");
        assertNull(KeptSecrets.get(Kind.PIN, "telegram", "777"), "a PIN isn't a password");
    }

    @Test
    void aPasswordsShapeIsALengthCapNotFourDigits() {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "x".repeat(KeptSecrets.PASSWORD_MAX + 1), AT);
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "too long: not kept");
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "a\nb", AT);
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "a line break: not kept");
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "", AT);
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "empty: not kept");
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "x".repeat(KeptSecrets.PASSWORD_MAX), AT);
        assertEquals("x".repeat(KeptSecrets.PASSWORD_MAX), KeptSecrets.get(Kind.PASSWORD, "telegram", "777"));
    }

    @Test
    void aRefusedPasswordIsKeptAsRefusedAndTheNewerWins() {
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", password(), AT);
        String kept = String.valueOf(Settings.get().vaultSecrets().get(KEY));
        KeptSecrets.refuse(Kind.PASSWORD, "telegram", "777", AT.plusSeconds(60));
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"));
        Settings.get().adoptVaultSecrets(Map.of(KEY, kept));
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "an older copy from another computer stays out");
        String newer = kept.substring(0, kept.indexOf(' ')) + " " + AT.plusSeconds(120);
        Settings.get().adoptVaultSecrets(Map.of(KEY, newer));
        assertEquals(password(), KeptSecrets.get(Kind.PASSWORD, "telegram", "777"), "a newer one goes in");
    }

    @Test
    void onlyAKeptPasswordsShapeIsTakenFromTheVault() {
        Settings.get().adoptVaultSecrets(Map.of(KEY, "plain words " + AT, "password.telegram.../x", "pYWJj " + AT,
                "password.telegram.778", "p" + "QQ".repeat(KeptSecrets.PASSWORD_MAX * 3) + " " + AT));
        assertTrue(Settings.get().vaultSecrets().keySet().stream().noneMatch(k -> k.startsWith("password.")),
                Settings.get().vaultSecrets().toString());
    }

    @Test
    void thePinKeepsItsShapeAndItsKey() {
        KeptSecrets.keep(Kind.PIN, "twitter", "99", "1234", AT);
        assertEquals("1234 " + AT, Settings.get().vaultSecrets().get("pin.twitter.99"), "as every computer already reads it");
        KeptSecrets.keep(Kind.PIN, "twitter", "99", "12345", AT.plusSeconds(1));
        assertEquals("1234", KeptSecrets.get(Kind.PIN, "twitter", "99"), "not a PIN's shape: not kept");
    }
}
