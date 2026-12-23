package app.unichat.service;

import app.unichat.api.BridgeSignIn;
import app.unichat.api.BrowserSignIn;
import app.unichat.api.SignIns;
import app.unichat.model.Network;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static app.unichat.service.ScriptedBridgeSignIn.step;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the person types to sign in never comes back: not in a screen, a problem, a toast or the log. */
class SignInSecretsTest {
    static final String PASSWORD = "hunter2-Pa55word";
    static final String PHONE = "+573001234567";
    static final String LONG = PASSWORD + "-long-enough-x";

    @Test
    void aRefusedValueIsNeverRepeated() {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        svc.signIn = bridge;
        BridgeSignIn.Field password = new BridgeSignIn.Field("password", "password", "Password", "", null, false, "^.{20,}$", List.of());
        bridge.flows = List.of(new BridgeSignIn.Flow("password", "Password", ""));
        bridge.starts.put("password", step("user_input", "fi.mau.password", List.of(password, BridgeFlowRunTest.PHONE_FIELD), null, null));
        bridge.afterSubmit.add(new BridgeSignIn.BridgeLoginException("M_FORBIDDEN", "Wrong password " + LONG + " for " + PHONE));
        List<SignIns.View> shown = new CopyOnWriteArrayList<>();
        PrintStream err = System.err; // NOPMD: CloseResource, the JVM's own, put back after
        ByteArrayOutputStream log = new ByteArrayOutputStream();
        try (PrintStream caught = new PrintStream(log, true, StandardCharsets.UTF_8)) {
            System.setErr(caught);
            BridgeFlowRun run = new BridgeFlowRun(Network.WHATSAPP, svc, Runnable::run, shown::add, () -> { }, () -> { },
                    new CookieSources(Network.WHATSAPP, BrowserSignIn.NONE, false, Runnable::run));
            run.begin();
            run.submit(Map.of("password", "short", "phone_number", PHONE)); // refused by the bridge's pattern
            run.submit(Map.of("password", LONG, "phone_number", "4455")); // the phone refused
            run.submit(Map.of("password", LONG, "phone_number", "+57 300 123 4567")); // sent, and the bridge's answer repeats both
            bridge.starts.put("password", step("user_input", "fi.mau.password", List.of(BridgeFlowRunTest.PHONE_FIELD,
                    new BridgeSignIn.Field("password", "password", "Password", "", null, false, null, List.of())), null, null));
            run.choose("retry");
        } finally {
            System.setErr(err);
        }
        String seen = shown.toString() + log.toString(StandardCharsets.UTF_8);
        assertTrue(shown.stream().anyMatch(v -> !v.problem().isEmpty()), "refusals were shown");
        for (String secret : List.of(PASSWORD, "short", PHONE, "4455")) {
            assertFalse(seen.contains(secret), "\"" + secret + "\" came back: " + seen);
        }
    }

    @Test
    void aBridgesMessageRepeatingAValueHasItHidden() {
        BridgeDemo svc = new BridgeDemo();
        ScriptedBridgeSignIn bridge = new ScriptedBridgeSignIn();
        svc.signIn = bridge;
        bridge.flows = List.of(new BridgeSignIn.Flow("phone", "Phone", ""));
        bridge.starts.put("phone", step("user_input", "fi.mau.phone", List.of(BridgeFlowRunTest.PHONE_FIELD), null, null));
        bridge.afterSubmit.add(new BridgeSignIn.BridgeLoginException("M_FORBIDDEN", "Number " + PHONE + " is banned"));
        List<SignIns.View> shown = new CopyOnWriteArrayList<>();
        BridgeFlowRun run = new BridgeFlowRun(Network.WHATSAPP, svc, Runnable::run, shown::add, () -> { }, () -> { },
                new CookieSources(Network.WHATSAPP, BrowserSignIn.NONE, false, Runnable::run));
        run.begin();
        run.submit(Map.of("phone_number", "+57 300 123 4567"));
        String problem = shown.getLast().problem();
        assertTrue(problem.contains("Number … is banned"), problem);
        assertFalse(problem.contains(PHONE), problem);
    }
}
