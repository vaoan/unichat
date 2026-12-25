package app.unichat;

import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Said;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The first screen's checks and words are the core's, so every window says the same. */
class CoreWelcomeTest {
    private final CoreWelcome welcome = new CoreWelcome(svc -> { }, () -> { });

    @Test
    void aBlankFieldIsRefusedBeforeAnythingIsAsked() {
        // Dialled, this address would fail with a connection's words, not the screen's.
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> welcome.login("http://127.0.0.1:1", " ", "p").get());
        Said said = assertInstanceOf(Said.class, e.getCause());
        assertEquals(I18n.t("login.fillAll"), said.getMessage());
        assertThrows(ExecutionException.class, () -> welcome.login("", "u", "p").get());
        assertThrows(ExecutionException.class, () -> welcome.login("http://x", "u", "").get());
    }

    @Test
    void aRefusalIsSaidInThePersonsWords() {
        ExecutionException e = assertThrows(ExecutionException.class,
                () -> welcome.login("http://127.0.0.1:1", "ana", "secret").get());
        Said said = assertInstanceOf(Said.class, e.getCause());
        assertEquals(Errors.shown(java.util.Objects.requireNonNull(said.getCause(), "the refusal keeps its cause for the log")), said.getMessage());
    }

    @Test
    void theHelpLinkIsTheCores() {
        assertEquals(I18n.t("login.help.address"), welcome.helpAddress());
        assertEquals(welcome.helpAddress(), welcome.forWindow("w").helpAddress());
    }
}
