package app.unichat.matrix;

import app.unichat.api.Computer;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.Settings;
import app.unichat.support.HandoffBox;
import app.unichat.support.I18n;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Telegram's passes as the sign-ins run them: handed over, the first pass runs on its own thread at once; its ask's line
 * is one of the sign-ins' while it's open and says why when it ends; and once the
 * session ends nothing more runs.
 */
class SharedSignInTelegramTest extends SharedSignInFixture {
    private static final String TG = "/telegram/_matrix/provision/v3/";
    private static final Computer DESK = new Computer("3d8c5b5a-2f3e-4e2a-9c73-8b4f9e3a4d66", "Escritorio", AT,
            List.of(new Computer.Signed("telegram", "@ana", true, "777")));
    private @Nullable String offWas;

    @BeforeEach
    void bridge() {
        offWas = Settings.get().getString(TelegramHandoff.OFF);
        Settings.get().set(TelegramHandoff.OFF, null);
        answers.put(TG + "whoami", new String[] {"200", "{\"logins\":[]}"});
        answers.put(TG + "login/flows", new String[] {"200", "{\"flows\":[{\"id\":\"qr\",\"name\":\"QR\",\"description\":\"\"}]}"});
        String qr = "{\"login_id\":\"Q1\",\"type\":\"display_and_wait\",\"step_id\":\"fi.mau.telegram.login.show_qr\","
                + "\"display_and_wait\":{\"type\":\"qr\",\"data\":\"" + FakeTelegramBridge.token(1) + "\"}}";
        answers.put(TG + "login/start/qr", new String[] {"200", qr});
        answers.put(TG + "login/step/Q1/fi.mau.telegram.login.show_qr/display_and_wait", new String[] {"200", qr});
        answers.put(TG + "login/cancel/Q1", new String[] {"200", "{}"});
    }

    @AfterEach
    void off() {
        Settings.get().set(TelegramHandoff.OFF, offWas);
    }

    @Test
    void anAsksLineIsTheSignInsWhileOpenAndSaysWhyWhenItEnds() throws Exception {
        SharedSignIn s = signIn();
        try {
            List<List<SignInOutcome>> whileOpen = new CopyOnWriteArrayList<>();
            CompletableFuture<SignInOutcome> ended = new CompletableFuture<>();
            s.listen(o -> {
                if (o.state() == State.FAILED) ended.complete(o);
            });
            s.handOver(new Handover(new HandoffBox() {
                @Override public void post(HandoffRequest ask) {
                    whileOpen.add(s.outcomes());
                    now.set(now.get().plus(TelegramAsk.ASK_FOR)); // nobody answers: its deadline comes
                }

                @Override public void withdraw() {
                    // Nothing to take back: the post kept nothing.
                }

                @Override public List<HandoffRequest> addressedHere() { return List.of(); }

                @Override public boolean anyAsked() { return false; }
            }, () -> List.of(DESK), o -> { }, t -> { }));
            SignInOutcome failed = ended.get();
            SignInOutcome asking = whileOpen.get(0).get(0);
            assertEquals(Network.TELEGRAM, asking.network());
            assertEquals(State.SIGNING_IN, asking.state());
            assertEquals("Escritorio", asking.from());
            assertEquals(SignInTexts.telegramNoAnswer("Escritorio"), failed.why());
            assertEquals(List.of(failed), s.outcomes(), "its line says why it ended");
        } finally {
            s.stop();
        }
    }

    @Test
    void afterTheSessionEndsNoPassRuns() throws Exception {
        SharedSignIn s = signIn();
        s.stop();
        s.handOver(new Handover(HandoffBox.NONE, () -> List.of(DESK), o -> { }, t -> { }));
        // A pass on the timer would ask the bridge first: the timer refused it, and the call returned.
        assertTrue(requestsTo("telegram").isEmpty(), requestsTo("telegram").toString());
    }

    /**
     * Telegram's two-step password asked after the desk let this computer in, none kept: that step is left for the
     * person, handed to Telegram's sign-in once, and to no other network's.
     */
    @Test
    void aPasswordStepLeftForThePersonIsHandedToTheSignInOnce() throws Exception {
        SharedSignIn s = signIn();
        try {
            SignInOutcome waiting = leftAtThePassword(s);
            assertEquals(State.NEEDS_PASSWORD, waiting.state(), "waits for the person, never a failure");
            assertEquals(SignInTexts.needsTelegramPassword(), waiting.why());
            assertEquals(List.of(waiting), s.outcomes(), "its line waits: at the list's foot, as X's PIN");
            assertNull(s.leftAt(Network.SIGNAL), "Telegram's alone");
            var left = s.leftAt(Network.TELEGRAM);
            assertEquals(FakeTelegramBridge.PASSWORD_STEP, left == null ? null : left.stepId());
            assertNull(s.leftAt(Network.TELEGRAM), "once: a sign-in cancelled or closed after it starts afresh");
        } finally {
            s.stop();
        }
    }

    /** The password typed at the step left and taken by Telegram: the line that waited for it goes at once. */
    @Test
    void theWaitingLineGoesOnceTelegramTakesThePassword() throws Exception {
        SharedSignIn s = signIn();
        try {
            leftAtThePassword(s);
            CompletableFuture<Void> gone = new CompletableFuture<>();
            s.onForgotten(() -> gone.complete(null));
            var asked = java.util.Objects.requireNonNull(s.leftAt(Network.TELEGRAM), "left for the person");
            var done = new app.unichat.api.BridgeSignIn.Step("Q1", "complete", "fi.mau.telegram.login.complete", "", List.of(), null, null, "777");
            s.answered(Network.TELEGRAM, asked, java.util.Map.of(FakeTelegramBridge.PASSWORD_STEP, "correct horse"), done);
            gone.get();
            assertEquals(List.of(), s.outcomes(), "nothing waits any more");
        } finally {
            s.stop();
            Settings.get().set("password.telegram.777", null);
        }
    }

    /**
     * The login left for the person is over (mautrix-telegram ends it after 10 minutes): the line still waits, and its
     * detail says what its button does now, the sign-in started again, its code asked again; told to whoever draws it.
     */
    @Test
    void aWaitingLineWhoseLoginIsOverSaysTheSignInStartsAgain() throws Exception {
        SharedSignIn s = signIn();
        try {
            leftAtThePassword(s);
            List<SignInOutcome> told = new CopyOnWriteArrayList<>();
            s.listen(told::add);
            now.set(now.get().plus(SharedSignIn.LEFT_FOR));
            s.retell();
            SignInOutcome line = s.outcomes().getFirst();
            assertEquals(State.NEEDS_PASSWORD, line.state());
            assertEquals(I18n.t("telegramHandoff.passwordStartsOver"), line.why());
            assertEquals(List.of(line), told, "told again, so the foot's detail changes");
            assertNull(s.leftAt(Network.TELEGRAM), "nothing to resume: the sign-in starts again");
            s.retell();
            assertEquals(1, told.size(), "told once");
        } finally {
            s.stop();
        }
    }

    /** The sign-in it was handed to was cancelled (or the bridge lost the login): the line says the sign-in starts again. */
    @Test
    void aWaitingLineWhoseResumedSignInWasLetGoSaysTheSignInStartsAgain() throws Exception {
        SharedSignIn s = signIn();
        try {
            leftAtThePassword(s);
            assertNotNull(s.leftAt(Network.TELEGRAM), "handed to the sign-in");
            assertEquals(SignInTexts.needsTelegramPassword(), s.outcomes().getFirst().why(), "while it's open, only the password is left");
            List<SignInOutcome> told = new CopyOnWriteArrayList<>();
            s.listen(told::add);
            s.leftGone(Network.SIGNAL);
            assertTrue(told.isEmpty(), "another network's sign-in changes nothing");
            s.leftGone(Network.TELEGRAM);
            assertEquals(State.NEEDS_PASSWORD, s.outcomes().getFirst().state());
            assertEquals(I18n.t("telegramHandoff.passwordStartsOver"), s.outcomes().getFirst().why());
            assertEquals(1, told.size(), "told, so the foot's detail changes");
        } finally {
            s.stop();
        }
    }

    /** mautrix-telegram ends a login 10 minutes after it began: a step left longer ago isn't offered. */
    @Test
    void aLeftStepIsOfferedOnlyWithinItsLoginsLife() throws Exception {
        SharedSignIn s = signIn();
        try {
            leftAtThePassword(s);
            now.set(now.get().plus(SharedSignIn.LEFT_FOR));
            assertNull(s.leftAt(Network.TELEGRAM));
        } finally {
            s.stop();
        }
    }

    /**
     * The password the person typed at Telegram's password step, once Telegram took it, is kept for the vault, and only
     * while this computer holds one; never what was typed at another step, one not taken, or another network's.
     */
    @Test
    void aTwoStepPasswordTelegramTookIsKeptOnlyWithTheVault() {
        String heldWas = Settings.get().getString(app.unichat.settings.KeptSecrets.VAULT_HELD);
        SharedSignIn s = signIn();
        try {
            var field = new app.unichat.api.BridgeSignIn.Field("password", FakeTelegramBridge.PASSWORD_STEP, "Password", "", null, false, null, List.of());
            var asked = new app.unichat.api.BridgeSignIn.Step("Q1", "user_input", FakeTelegramBridge.PASSWORD_STEP, "", List.of(field), null, null, null);
            var other = new app.unichat.api.BridgeSignIn.Step("Q1", "user_input", "fi.mau.telegram.login.code", "", List.of(field), null, null, null);
            var done = new app.unichat.api.BridgeSignIn.Step("Q1", "complete", "fi.mau.telegram.login.complete", "", List.of(), null, null, "777");
            var again = new app.unichat.api.BridgeSignIn.Step("Q1", "user_input", FakeTelegramBridge.PASSWORD_INCORRECT, "", List.of(field), null, null, null);
            java.util.Map<String, String> typed = java.util.Map.of(FakeTelegramBridge.PASSWORD_STEP, "correct horse");
            Settings.get().set(app.unichat.settings.KeptSecrets.VAULT_HELD, null);
            s.answered(Network.TELEGRAM, asked, typed, done);
            assertNull(kept(), "no vault here: never written");
            Settings.get().set(app.unichat.settings.KeptSecrets.VAULT_HELD, "v1");
            s.answered(Network.TELEGRAM, other, typed, done);
            s.answered(Network.TELEGRAM, asked, typed, again);
            s.answered(Network.SIGNAL, asked, typed, done);
            assertNull(kept(), "another step, one not taken, another network: nothing kept");
            s.answered(Network.TELEGRAM, asked, typed, done);
            assertEquals("correct horse", kept());
        } finally {
            s.stop();
            Settings.get().set(app.unichat.settings.KeptSecrets.VAULT_HELD, heldWas);
            Settings.get().set("password.telegram.777", null);
        }
    }

    private static @Nullable String kept() {
        return app.unichat.settings.KeptSecrets.get(app.unichat.settings.KeptSecrets.Kind.PASSWORD, "telegram", "777");
    }

    /** A bridge whose login shows no Telegram login code: nothing is posted, and the ask ends saying so. */
    @Test
    void aLoginWithoutACodeSaysSo() throws Exception {
        String noCode = "{\"login_id\":\"Q1\",\"type\":\"display_and_wait\",\"step_id\":\"fi.mau.telegram.login.show_qr\","
                + "\"display_and_wait\":{\"type\":\"qr\",\"data\":\"https://example.org/\"}}";
        answers.put(TG + "login/start/qr", new String[] {"200", noCode});
        SharedSignIn s = signIn();
        try {
            List<HandoffRequest> posted = new CopyOnWriteArrayList<>();
            CompletableFuture<SignInOutcome> ended = new CompletableFuture<>();
            s.listen(o -> {
                if (o.state() == State.FAILED) ended.complete(o);
            });
            s.handOver(new Handover(new HandoffBox() {
                @Override public void post(HandoffRequest ask) { posted.add(ask); }

                @Override public void withdraw() {
                    // Nothing was posted.
                }

                @Override public List<HandoffRequest> addressedHere() { return List.of(); }

                @Override public boolean anyAsked() { return false; }
            }, () -> List.of(DESK), o -> { }, t -> { }));
            assertEquals(SignInTexts.telegramNoCode("Escritorio"), ended.get().why());
            assertTrue(posted.isEmpty(), "nothing posted");
        } finally {
            s.stop();
        }
    }

    /** A hand-over the desk lets in, Telegram then asking for the two-step password: how it ended. */
    private SignInOutcome leftAtThePassword(SharedSignIn s) throws InterruptedException, java.util.concurrent.ExecutionException {
        CompletableFuture<SignInOutcome> ended = new CompletableFuture<>();
        s.listen(o -> {
            if (o.state() != State.SIGNING_IN) ended.complete(o);
        });
        s.handOver(new Handover(new HandoffBox() {
            @Override public void post(HandoffRequest ask) {
                // The desk let it in: the next look at the login finds Telegram asking for the password.
                answers.put(TG + "login/step/Q1/fi.mau.telegram.login.show_qr/display_and_wait",
                        new String[] {"200", FakeTelegramBridge.passwordStep(FakeTelegramBridge.PASSWORD_STEP)});
            }

            @Override public void withdraw() {
                // Nothing to take back: the post kept nothing.
            }

            @Override public List<HandoffRequest> addressedHere() { return List.of(); }

            @Override public boolean anyAsked() { return false; }
        }, () -> List.of(DESK), o -> { }, t -> { }));
        return ended.get();
    }
}
