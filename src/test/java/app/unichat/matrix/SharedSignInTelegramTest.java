package app.unichat.matrix;

import app.unichat.api.Computer;
import app.unichat.model.Network;
import app.unichat.service.Handover;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.service.SignInTexts;
import app.unichat.settings.Settings;
import app.unichat.support.HandoffBox;
import app.unichat.support.HandoffRequest;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
