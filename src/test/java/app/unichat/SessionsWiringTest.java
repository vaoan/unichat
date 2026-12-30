package app.unichat;

import app.unichat.model.Network;
import app.unichat.service.BridgeDemo;
import app.unichat.service.MockChatService;
import app.unichat.service.SignInOutcome;
import app.unichat.support.SharedSession;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the vault carries reaches only a service that signs in through bridges; each outcome is told as it ends. */
class SessionsWiringTest {
    private static final SharedSession IG = new SharedSession("instagram", "4242", Instant.parse("2026-12-01T10:00:00Z"), false,
            Map.of("sessionid", "made-up-1"));
    private static final SharedSession SLACK = new SharedSession("slack", "T1", Instant.parse("2026-12-01T10:00:00Z"), false,
            Map.of("auth_token", "made-up-2", "cookie_token", "made-up-3"));

    @Test
    void whatTheVaultCarriesGoesToABridgeServiceOnly() {
        MockChatService demo = new MockChatService();
        BridgeDemo bridges = new BridgeDemo();
        try {
            SessionCore.signInFrom(demo, o -> { }).accept(List.of(IG, SLACK), List.of()); // the demo signs nothing in, and nothing breaks
            SessionCore.signInFrom(bridges, o -> { }).accept(List.of(IG, SLACK), List.of());
            assertEquals(List.of(IG, SLACK), bridges.asked.stream().flatMap(List::stream).toList());
            assertEquals(List.of(java.util.Set.of(IG.key(), SLACK.key())), bridges.vaultCarried, "every key it carries, told once before them");
        } finally {
            demo.stop();
            bridges.stop();
        }
    }

    /** This computer's own values (its working sessions) go to the sign-in first: what differs from the vault's takes the vault's. */
    @Test
    void thisComputersOwnValuesAreHandedBeforeTheVaults() {
        BridgeDemo bridges = new BridgeDemo();
        try {
            SharedSession mine = new SharedSession("instagram", "4242", Instant.parse("2026-11-01T10:00:00Z"), false,
                    Map.of("sessionid", "made-up-older"));
            SessionCore.signInFrom(bridges, o -> { }).accept(List.of(IG), List.of(mine));
            assertEquals(List.of(List.of(mine)), bridges.hereHanded);
            assertEquals(List.of(List.of(IG)), bridges.asked);
            assertEquals("signIn", bridges.signInCalls.get(bridges.signInCalls.size() - 1), "the sign-in asked last: " + bridges.signInCalls);
            assertTrue(bridges.signInCalls.indexOf("here") < bridges.signInCalls.indexOf("signIn"), "here before the first sign-in: " + bridges.signInCalls);
        } finally {
            bridges.stop();
        }
    }

    @Test
    void telegramIsHandedOverToABridgeServiceOnlyAndWhatItLetsInIsAToastAndANotice() {
        MockChatService demo = new MockChatService();
        BridgeDemo bridges = new BridgeDemo();
        try {
            List<String> toasts = new CopyOnWriteArrayList<>();
            List<String> notices = new CopyOnWriteArrayList<>();
            SignInTold told = new SignInTold(toasts::add, (title, body, state) -> notices.add(state + " " + title + " | " + body));
            SessionCore.handOver(demo, app.unichat.support.HandoffBox.NONE, List::of, told); // the demo has no bridges: nothing
            SessionCore.handOver(bridges, app.unichat.support.HandoffBox.NONE, List::of, told);
            assertEquals(1, bridges.handedOver.size());
            app.unichat.service.Handover h = bridges.handedOver.get(0);
            assertEquals(app.unichat.support.HandoffBox.NONE, h.box());
            String line = app.unichat.service.SignInTexts.letIn("Portátil", "Colombia", false);
            h.tell().accept(line);
            assertEquals(List.of(line), toasts);
            assertEquals(List.of("SIGNED_IN Telegram | " + line), notices);
            h.ended().accept(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.SIGNED_IN, null, "Ana", "Escritorio"));
            assertEquals(2, toasts.size(), "an ask of this computer's that ended is told as the vault's sign-ins are: " + toasts);
        } finally {
            demo.stop();
            bridges.stop();
        }
    }

    @Test
    void telegramsAccountGoesInThisComputersFileWithItsLoginIdAndNoOtherDoes() {
        var tg = SessionCore.signed(new app.unichat.model.Account("telegram:777", Network.TELEGRAM, "@ana",
                app.unichat.model.AccountStatus.CONNECTED, null));
        assertEquals(new app.unichat.api.Computer.Signed("telegram", "@ana", true, "777"), tg);
        var wa = SessionCore.signed(new app.unichat.model.Account("whatsapp:5550", Network.WHATSAPP, "Casa",
                app.unichat.model.AccountStatus.CONNECTED, null));
        assertNull(wa.id(), "only Telegram's is checked by another computer");
    }

    @Test
    void eachOutcomeThatEndsIsTold() {
        BridgeDemo bridges = new BridgeDemo();
        try {
            bridges.answer = List.of(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNED_IN, null));
            List<SignInOutcome> told = new CopyOnWriteArrayList<>();
            SessionCore.signInFrom(bridges, told::add).accept(List.of(IG), List.of());
            assertEquals(bridges.answer, told);
        } finally {
            bridges.stop();
        }
    }

    @Test
    void eachOutcomeIsAToastAndADesktopNoticeNamingTheAccount() {
        BridgeDemo bridges = new BridgeDemo();
        try {
            bridges.answer = List.of(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNED_IN, null, "Ana"),
                    new SignInOutcome(Network.X, "99", SignInOutcome.State.NEEDS_PIN, null));
            List<String> toasts = new CopyOnWriteArrayList<>();
            List<String> notices = new CopyOnWriteArrayList<>();
            SessionCore.signInFrom(bridges, new SignInTold(toasts::add, (title, body, state) -> notices.add(state + " " + title + " | " + body)))
                    .accept(List.of(IG), List.of());
            assertEquals(List.of("Instagram · Ana: Sesión iniciada desde la bóveda", "X · 99: Falta tu PIN de X Chat para terminar"), toasts);
            assertEquals(List.of("SIGNED_IN Sesión iniciada desde la bóveda | Instagram · Ana",
                    "NEEDS_PIN Falta tu PIN de X Chat para terminar | X · 99"), notices);
        } finally {
            bridges.stop();
        }
    }

    /** The vault's entries come again every round, so a failure tried again says so once, not every minute. */
    @Test
    void theSameOutcomeAgainIsToldOnce() {
        List<String> toasts = new CopyOnWriteArrayList<>();
        SignInTold told = new SignInTold(toasts::add, (title, body, state) -> { });
        SignInOutcome failed = new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.FAILED, null);
        told.accept(failed);
        told.accept(failed);
        assertEquals(1, toasts.size(), toasts.toString());
        told.accept(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNED_IN, null));
        told.accept(new SignInOutcome(Network.INSTAGRAM, "4243", SignInOutcome.State.FAILED, null));
        assertEquals(3, toasts.size(), "another state, another account: told " + toasts);
    }

    /** Telegram waiting for its two-step password says why in its notice, as a failure does; X's PIN line says its state alone. */
    @Test
    void aWaitingPasswordsNoticeSaysWhyAndAPinsItsStateAlone() {
        List<String> notices = new CopyOnWriteArrayList<>();
        SignInTold told = new SignInTold(t -> { }, (title, body, state) -> notices.add(body));
        String why = app.unichat.service.SignInTexts.needsTelegramPassword();
        told.accept(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.NEEDS_PASSWORD, why, null, "Escritorio"));
        told.accept(new SignInOutcome(Network.X, "99", SignInOutcome.State.NEEDS_PIN, "Wrong PIN, 9 tries left"));
        assertEquals(2, notices.size());
        assertTrue(notices.get(0).endsWith(": " + why), notices.toString());
        assertFalse(notices.get(1).contains("Wrong PIN"), "the bridge's words stay on the accounts page: " + notices);
    }

    /**
     * A failure's notice says why, not only that it failed (2026-12-30: Telegram's hand-over failed on the person's
     * Windows PC and its desktop notice said nothing of the password Telegram asked for).
     */
    @Test
    void aFailuresDesktopNoticeSaysWhy() {
        List<String> notices = new CopyOnWriteArrayList<>();
        SignInTold told = new SignInTold(t -> { }, (title, body, state) -> notices.add(body));
        String why = app.unichat.service.SignInTexts.needsTelegramPassword();
        told.accept(new SignInOutcome(Network.TELEGRAM, "@ana", SignInOutcome.State.FAILED, why, null, "Escritorio"));
        assertEquals(1, notices.size());
        assertTrue(notices.get(0).contains(why), notices.toString());
        assertTrue(notices.get(0).startsWith("Telegram · @ana"), notices.toString());
    }

    /** A failure always carries a reason: one said without its own gets the plain one. */
    @Test
    void aFailureWithoutItsOwnReasonStillHasOne() {
        SignInOutcome failed = new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.FAILED, null);
        assertEquals(app.unichat.support.I18n.t("sharedSignIn.noReason"), failed.why());
        assertNull(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNED_IN, null).why(), "only a failure needs one");
    }

    /** A failure tried again is told once, whatever "signing in" came between. */
    @Test
    void aFailureTriedAgainIsToldOnceWhateverCameBetween() {
        List<String> toasts = new CopyOnWriteArrayList<>();
        List<String> notices = new CopyOnWriteArrayList<>();
        SignInTold told = new SignInTold(toasts::add, (title, body, state) -> notices.add(state.name()));
        SignInOutcome failed = new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.FAILED, null);
        told.accept(failed);
        told.accept(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNING_IN, null));
        told.accept(failed);
        assertEquals(List.of("FAILED"), notices, "one desktop warning");
        assertEquals(1, toasts.size(), toasts.toString());
    }
}
