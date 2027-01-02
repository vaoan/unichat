package app.unichat;

import app.unichat.support.Errors;
import app.unichat.support.I18n;
import app.unichat.support.Said;
import org.junit.jupiter.api.Test;

import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The first screen's checks and words are the core's, so every window says the same. */
class CoreWelcomeTest {
    private final CoreWelcome welcome = new CoreWelcome(w -> { }, svc -> { }, () -> { });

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

    /**
     * A window asking the core to quit (a web window's "Salir"): the core's log says that window's person quit, and the
     * Java window went because the core asked (both said "its core stopped" before, the review).
     */
    @Test
    void aWindowAskingToQuitIsSaidAsItsPersonsAndTheOthersAsTheCores() throws Exception {
        java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();
        app.unichat.service.WindowStates states = app.unichat.service.WindowStates.inMemory(); // this test's own
        CoreWelcome quitting = new CoreWelcome(states::quitAskedBy, svc -> { }, () -> ended.set(true));
        states.of(app.unichat.service.JavaWindowOpener.ID).focus(false); // the Java window there
        try (app.unichat.support.ErrLines err = new app.unichat.support.ErrLines()) {
            quitting.forWindow("welcome-test-tab").quit();
            assertTrue(ended.get(), "the whole Unichat ends");
            states.gone("welcome-test-tab");
            states.gone(app.unichat.service.JavaWindowOpener.ID);
            assertEquals(java.util.List.of("A web window went: " + app.unichat.api.WindowEnd.QUIT.why() + ".",
                    "The Java window went: " + app.unichat.api.WindowEnd.CORE_QUIT.why() + "."),
                    err.lines().stream().filter(l -> l.contains(" window went")).toList());
        }
    }
}
