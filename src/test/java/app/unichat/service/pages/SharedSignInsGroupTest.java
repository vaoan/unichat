package app.unichat.service.pages;

import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.api.SettingsPages.Kind;
import app.unichat.api.SettingsPages.Tone;
import app.unichat.api.SignIns;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.AccountsDemo;
import app.unichat.service.FakeSession;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.ExecutionException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Ajustes → Cuentas shows each account signed in by itself from the vault, each failure with a way back, and X's PIN. */
class SharedSignInsGroupTest {
    @TempDir
    Path dir;
    private final Preferences before = Core.preferences();
    private final AccountsDemo svc = new AccountsDemo();
    private final AccountsPage page = new AccountsPage();
    private Context c;

    @BeforeEach
    void prefs() {
        Core.use(new MemoryPreferences(dir));
        c = Contexts.of(svc, new FakeSession(), () -> { });
    }

    @AfterEach
    void back() {
        Core.use(before);
        svc.stop();
    }

    private Drawn draw() { return page.draw(c); }

    /** Why {@code id}'s press failed, in the person's words. */
    private String refused(String id) {
        ExecutionException e = assertThrows(ExecutionException.class, () -> draw().press(id, "").get());
        return String.valueOf(app.unichat.Present.of(e.getCause()).getMessage());
    }

    @Test
    void eachSignInAndEachFailureIsShownWithAWayBack() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.INSTAGRAM, "4242", State.SIGNED_IN, null, "ana.ig"),
                new SignInOutcome(Network.X, "99", State.FAILED, "the token expired", null));
        Drawn d = draw();
        assertEquals("Instagram · ana.ig", d.item("signIn.0").label(), "by the name the bridge gave");
        assertEquals(I18n.t("sharedSignIn.signedIn"), d.item("signIn.0").help());
        assertFalse(d.has("signIn.0.again"), "nothing to do for one signed in");
        assertEquals(I18n.t("sharedSignIn.failed") + " — the token expired", d.item("signIn.1").help(), "with the bridge's words");
        assertEquals(Tone.WARNING, d.item("signIn.1").tone());
        assertEquals(SignInTexts.said(svc.outcomes.get(1)), d.item("signIn.1").a11y());
        assertEquals(I18n.t("sharedSignIn.againA11y", "X"), d.item("signIn.1.again").a11y());
        assertEquals(0, d.page().groups().indexOf(d.page().groups().stream()
                .filter(g -> g.items().stream().anyMatch(i -> i.id().equals("signIn.0"))).findFirst().orElseThrow()), "above the accounts");
        var _ = d.press("signIn.1.again", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.X, SignIns.PAGE), c.place().place().sheet(), "that network's sign-in");
    }

    /** Telegram waiting for its two-step password: said so, with its way to the sign-in left at that step. */
    @Test
    void telegramWaitingForItsPasswordOffersTypingIt() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.TELEGRAM, "@ana", State.NEEDS_PASSWORD, SignInTexts.needsTelegramPassword(), null, "Escritorio"));
        Drawn d = draw();
        assertEquals(I18n.t("sharedSignIn.needsPassword") + " — " + SignInTexts.needsTelegramPassword(), d.item("signIn.0").help());
        assertEquals(Tone.WARNING, d.item("signIn.0").tone());
        assertEquals(I18n.t("alerts.typePassword"), d.item("signIn.0.again").label());
        assertEquals(I18n.t("alerts.typePasswordA11y", "Telegram"), d.item("signIn.0.again").a11y());
        assertFalse(d.has("signIn.0.pin"), "typed at Telegram's own step, not here");
        var _ = d.press("signIn.0.again", "").get();
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.TELEGRAM, SignIns.PAGE), c.place().place().sheet());
    }

    @Test
    void nothingSignedInByItselfShowsNoGroup() {
        assertFalse(draw().page().groups().stream().anyMatch(g -> g.title().equals(I18n.t("recover.signInsTitle"))));
    }

    @Test
    void thePinIsFourDigitsCheckedInTheCore() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.NEEDS_PIN, null, null));
        assertEquals(Kind.SECRET, draw().item("signIn.0.pin").kind());
        assertEquals(I18n.t("sharedSignIn.pinA11y", "X"), draw().item("signIn.0.pin").a11y());
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"), "nothing typed");
        draw().set("signIn.0.pin", "12a4");
        assertEquals(app.unichat.api.SettingsPages.HELD, draw().item("signIn.0.pin").value(), "held, never shown");
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"));
        assertEquals("", draw().item("signIn.0.pin").value(), "used up: the window empties it");
        draw().set("signIn.0.pin", "12345");
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"));
        assertTrue(svc.pins.isEmpty(), "never sent: " + svc.pins);
        draw().set("signIn.0.pin", "1234");
        assertEquals(app.unichat.api.SettingsPages.HELD, draw().item("signIn.0.pin").value(), "a secret is never drawn back, only held");
        var _ = draw().press("signIn.0.send", "").get();
        assertEquals(List.of("X 99 1234"), svc.pins);
        assertEquals(List.of("X · 99: " + I18n.t("sharedSignIn.signedIn")), Contexts.TOASTS, "how it went is said");
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"), "not kept once sent");
        assertEquals(List.of("X 99 1234"), svc.pins);
    }

    @Test
    void cancelGivesUpAndWhatWasTypedGoesWithIt() throws Exception {
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.NEEDS_PIN, null, null));
        draw().set("signIn.0.pin", "1234");
        var _ = draw().press("signIn.0.cancel", "").get();
        assertEquals(List.of("X 99"), svc.cancelled);
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"), "cancelled: the PIN went");
    }

    @Test
    void leavingThePageForgetsWhatWasTyped() {
        svc.outcomes = List.of(new SignInOutcome(Network.X, "99", State.NEEDS_PIN, null, null));
        draw().set("signIn.0.pin", "1234");
        page.left("w");
        assertEquals(I18n.t("sharedSignIn.pinShape"), refused("signIn.0.send"));
        assertTrue(svc.pins.isEmpty());
    }
}
