package app.unichat.cloud;

import app.unichat.settings.KeptSecrets;
import app.unichat.settings.KeptSecrets.Kind;
import app.unichat.settings.Settings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * Telegram's two-step password is kept for the vault alone: a computer that lets go of the vault (turned off, deleted,
 * forgotten here) deletes it; X's PIN stays, as it always did.
 */
class VaultLetGoTest {
    private static final Instant AT = Instant.parse("2026-12-30T17:00:00Z");

    @AfterEach
    void clean() {
        Settings.get().set("password.telegram.777", null);
        Settings.get().set("pin.twitter.99", null);
        Settings.get().set(KeptSecrets.VAULT_HELD, null);
    }

    @Test
    void lettingGoOfTheVaultDeletesTheKeptPassword() {
        Settings.get().set(KeptSecrets.VAULT_HELD, "v1");
        KeptSecrets.keep(Kind.PASSWORD, "telegram", "777", "correct horse", AT);
        KeptSecrets.keep(Kind.PIN, "twitter", "99", "1234", AT);
        assertEquals("correct horse", KeptSecrets.get(Kind.PASSWORD, "telegram", "777"));
        VaultParts.forget();
        assertNull(KeptSecrets.get(Kind.PASSWORD, "telegram", "777"));
        assertNull(Settings.get().getString("password.telegram.777"), "nothing of it left on this computer");
        assertEquals("1234", KeptSecrets.get(Kind.PIN, "twitter", "99"));
    }
}
