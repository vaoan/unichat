package app.unichat.matrix;

import app.unichat.model.Network;
import app.unichat.service.SignInOutcome;
import app.unichat.service.SignInOutcome.State;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Each way a shared sign-in fails says its own reason (the person's Windows PC, 2026-12-30, showed a failure with none). */
class SharedSignInReasonsTest extends SharedSignInFixture {
    @Test
    void stoppedMidWayAndAfterTheEndSayItStopped() throws Exception {
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch never = new CountDownLatch(1);
        SharedSignIn s = signIn((n, c) -> {
            if (c.equals("ping")) return "You're not logged in";
            asked.countDown();
            never.await();
            return "Successfully logged in as @someone";
        }, Duration.ofDays(365));
        var running = s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN))));
        asked.await();
        s.stop();
        running.get();
        assertEquals(I18n.t("sharedSignIn.stopped"), s.outcomes().get(0).why());
        assertEquals(I18n.t("sharedSignIn.stopped"), s.submitPin(Network.X, "99", "1234").get().why(), "after the end");
    }

    @Test
    void aPinForAnAccountNothingWaitsForSaysSo() throws Exception {
        SignInOutcome o = signIn().submitPin(Network.X, "99", "1234").get();
        assertEquals(State.FAILED, o.state());
        assertEquals(I18n.t("sharedSignIn.nothingWaits"), o.why());
    }

    /** The PIN's step gone, the login started again, and that one's step gone too: the login is gone, said so. */
    @Test
    void aPinWhoseLoginIsGoneTwiceSaysTheLoginIsGone() throws Exception {
        xAsksForThePin();
        answerInTurn("twitter", "/v3/login/start/cookies", xCookies("T1"), xCookies("T2"));
        String gone = "{\"errcode\":\"M_NOT_FOUND\",\"error\":\"Login not found\"}";
        answer("twitter", "/v3/login/step/T1/fi.mau.twitter.login.juicebox_pin/user_input", 404, gone);
        answer("twitter", "/v3/login/step/T2/fi.mau.twitter.login.enter_cookies/cookies", xPin("T2"));
        answer("twitter", "/v3/login/step/T2/fi.mau.twitter.login.juicebox_pin/user_input", 404, gone);
        SharedSignIn s = signIn();
        s.signIn(List.of(session("twitter", "99", X_VALUES))).get();
        SignInOutcome o = s.submitPin(Network.X, "99", "1234").get();
        assertEquals(State.FAILED, o.state());
        assertEquals(I18n.t("sharedSignIn.loginGone"), o.why());
    }

    @Test
    void discordsBotNotAnsweringInTimeSaysSo() throws Exception {
        CountDownLatch never = new CountDownLatch(1);
        SharedSignIn s = signIn((n, c) -> {
            if (c.equals("ping")) return "You're not logged in";
            never.await();
            return "";
        }, Duration.ofMillis(1));
        try {
            List<SignInOutcome> out = s.signIn(List.of(session("discord", "1234567890", Map.of("token", TOKEN)))).get();
            assertEquals(I18n.t("sharedSignIn.botNoAnswer"), out.get(0).why());
        } finally {
            never.countDown();
            s.stop();
        }
    }

    /** Values the vault holds that can't sign in (Discord's without its token): refused, with a reason of its own. */
    @Test
    void valuesRefusedWithoutTheBridgesWordsStillSayWhy() throws Exception {
        List<SignInOutcome> out = signIn().signIn(List.of(session("discord", "1234567890", Map.of("other", "x")))).get();
        assertEquals(State.FAILED, out.get(0).state());
        assertEquals(I18n.t("sharedSignIn.refused"), out.get(0).why());
    }
}
