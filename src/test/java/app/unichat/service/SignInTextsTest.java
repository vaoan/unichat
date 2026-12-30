package app.unichat.service;

import app.unichat.api.BrowserSession;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SignInTextsTest {
    private static final app.unichat.api.SessionCookies NO_COOKIES = new app.unichat.api.SessionCookies(Network.INSTAGRAM, java.util.Map.of());

    @Test
    void missingMessageNamesCookiesAndNetwork() {
        assertEquals("Al archivo le falta: auth_token, ct0. Exporta las cookies con la sesión de "
                + Network.X.displayName() + " abierta.",
                SignInTexts.missingMessage(Network.X, List.of("auth_token", "ct0")));
    }

    /** The replies as the mautrix bridges write them (their sources), always in English: only those words are read. */
    @Test
    void loginRepliesAreReadByTheirEnglishTokens() {
        assertTrue(SignInTexts.loggedIn("Successfully logged in as +573001112233"));
        assertTrue(SignInTexts.loggedIn("Successfully logged into Acme as ana@acme.com"));
        assertTrue(SignInTexts.failed("Login failed: login cancelled while waiting for approval: context canceled"));
        assertTrue(SignInTexts.failed("Pairing timed out, please try again"));
        assertTrue(SignInTexts.failed("Invalid phone number, please try again"));
        assertTrue(SignInTexts.asksInput("Enter the login code Telegram sent you", Network.TELEGRAM));
        assertTrue(SignInTexts.asksInput("Incorrect password, please try again.", Network.TELEGRAM));
        assertFalse(SignInTexts.asksInput("Scan the QR code on your Signal app to log in", Network.SIGNAL));
        assertTrue(SignInTexts.asksInput("Enter a JSON object with your cookies", Network.INSTAGRAM), "off a QR network, always");
        // No bridge says these: a Spanish word is no sign of anything.
        assertFalse(SignInTexts.loggedIn("Sesión iniciada como Ana"));
        assertFalse(SignInTexts.asksInput("Escribe la contraseña", Network.TELEGRAM));
        assertFalse(SignInTexts.asksInput("Escribe el código", Network.WHATSAPP));
    }

    @Test
    void telegramSigningInFromAnotherComputerSaysWhichAndWhatTheOtherComputerSays() {
        SignInOutcome asking = new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.SIGNING_IN, null, null, "Escritorio");
        assertEquals("Iniciando sesión desde Escritorio…", SignInTexts.state(asking));
        assertEquals("Iniciando sesión desde la bóveda…",
                SignInTexts.state(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.SIGNING_IN, null)), "from the vault");
        assertEquals("Telegram inició sesión en Portátil", SignInTexts.letIn("Portátil"));
        assertTrue(SignInTexts.needsTelegramPassword().contains("contraseña"), SignInTexts.needsTelegramPassword());
    }

    @Test
    void sessionLabelIncludesBrowserAndProfile() {
        assertEquals("Usar tu sesión de Instagram de Firefox (default)",
                SignInTexts.sessionLabel("Instagram", new BrowserSession("Firefox", "default", NO_COOKIES)));
        assertEquals("Usar tu sesión de Instagram de Chrome",
                SignInTexts.sessionLabel("Instagram", new BrowserSession("Chrome", "", NO_COOKIES)));
    }
}
