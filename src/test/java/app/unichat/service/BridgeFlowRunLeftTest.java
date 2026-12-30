package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static app.unichat.service.ScriptedBridgeSignIn.complete;
import static app.unichat.service.ScriptedBridgeSignIn.step;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A sign-in that opens where one by itself left its login for the person (Telegram's two-step password, after another
 * computer let this one in): only the password is typed, and what was typed reaches the core with what came next, so
 * the core keeps the password Telegram took. A step the bridge no longer has starts the sign-in over.
 */
class BridgeFlowRunLeftTest {
    private static final BridgeSignIn.Field PASSWORD = new BridgeSignIn.Field("password", "fi.mau.telegram.login.password", "Password", "",
            null, false, null, List.of());
    private static final BridgeSignIn.Step PASSWORD_STEP = step("user_input", "fi.mau.telegram.login.password", List.of(PASSWORD), null, null);

    private final BridgeDemo svc = new BridgeDemo();
    private final ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
    private final List<SignIns.View> shown = new CopyOnWriteArrayList<>();
    private final AtomicInteger done = new AtomicInteger();

    BridgeFlowRunLeftTest() {
        svc.signIn = bridge;
    }

    private BridgeFlowRun run(Network n) {
        return new BridgeFlowRun(n, svc, Runnable::run, shown::add, done::incrementAndGet, () -> { },
                new CookieSources(n, BrowserSignIn.NONE, false, Runnable::run));
    }

    /** A made-up password, built at run time. */
    private static String password() {
        return String.join("-", "made", "up", "pw");
    }

    @Test
    void aSignInLeftAtTelegramsPasswordOpensThere() {
        svc.left = PASSWORD_STEP;
        bridge.flows = List.of(BridgeFlowRunTest.QR);
        BridgeFlowRun run = run(Network.TELEGRAM);
        run.begin();
        assertEquals(0, bridge.flowsAsked(), "no new login: the one left goes on");
        assertEquals(List.of(), bridge.started());
        assertEquals(SignIns.Screen.STEP, shown.getLast().screen());
        assertEquals(List.of(SignIns.Input.PASSWORD), shown.getLast().fields().stream().map(SignIns.Field::input).toList(), "only the password");
        bridge.afterSubmit.add(complete());
        run.submit(Map.of("fi.mau.telegram.login.password", password()));
        assertEquals(List.of(Map.of("fi.mau.telegram.login.password", password())), bridge.submitted());
        assertEquals(SignIns.Screen.DONE, shown.getLast().screen());
        assertEquals(List.of("TELEGRAM fi.mau.telegram.login.password [fi.mau.telegram.login.password] fi.mau.login.complete"), svc.answered,
                "the core hears what was typed and what came of it");
    }

    @Test
    void aLeftStepTheBridgeNoLongerHasStartsTheSignInOver() {
        svc.left = PASSWORD_STEP;
        bridge.flows = List.of(BridgeFlowRunTest.PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(BridgeFlowRunTest.PHONE_FIELD), null, null));
        BridgeFlowRun run = run(Network.TELEGRAM);
        run.begin();
        bridge.afterSubmit.add(new BridgeSignIn.BridgeLoginException("M_NOT_FOUND", "Login not found", 404));
        run.submit(Map.of("fi.mau.telegram.login.password", password()));
        assertEquals(1, bridge.flowsAsked(), "started over");
        assertEquals(List.of(Network.TELEGRAM), svc.leftGone, "the core hears it: its line says the sign-in starts again");
        assertEquals(List.of("phone"), bridge.started());
        assertTrue(shown.stream().noneMatch(v -> String.valueOf(v).contains(password())), "the password shows nowhere");
    }

    @Test
    void anotherNetworkOrNothingLeftStartsAsAlways() {
        svc.left = null;
        bridge.flows = List.of(BridgeFlowRunTest.PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(BridgeFlowRunTest.PHONE_FIELD), null, null));
        run(Network.TELEGRAM).begin();
        assertEquals(1, bridge.flowsAsked());
        svc.left = PASSWORD_STEP;
        run(Network.WHATSAPP).begin();
        assertEquals(2, bridge.flowsAsked(), "only Telegram's sign-in opens where the hand-over left it");
    }

    /** Closing a sign-in that opened at the step left for the person lets it go: the core hears it. */
    @Test
    void cancellingASignInLeftAtThePasswordTellsTheCore() {
        svc.left = PASSWORD_STEP;
        BridgeFlowRun run = run(Network.TELEGRAM);
        run.begin();
        run.cancel();
        assertEquals(List.of(Network.TELEGRAM), svc.leftGone);
        assertEquals(List.of(PASSWORD_STEP), bridge.cancelled(), "the bridge's login cancelled too");
    }

    /** A sign-in that started as always lets nothing go when cancelled. */
    @Test
    void cancellingAnOrdinarySignInTellsTheCoreNothing() {
        bridge.flows = List.of(BridgeFlowRunTest.PHONE);
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(BridgeFlowRunTest.PHONE_FIELD), null, null));
        BridgeFlowRun run = run(Network.TELEGRAM);
        run.begin();
        run.cancel();
        assertEquals(List.of(), svc.leftGone);
    }
}
