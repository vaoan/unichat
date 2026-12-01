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
            UnichatApp.signInFrom(demo).accept(List.of(IG, SLACK)); // the demo signs nothing in, and nothing breaks
            UnichatApp.signInFrom(bridges).accept(List.of(IG, SLACK));
            assertEquals(List.of(IG, SLACK), bridges.asked.stream().flatMap(List::stream).toList());
        } finally {
            demo.stop();
            bridges.stop();
        }
    }

    @Test
    void eachOutcomeThatEndsIsTold() {
        BridgeDemo bridges = new BridgeDemo();
        try {
            bridges.answer = List.of(new SignInOutcome(Network.INSTAGRAM, "4242", SignInOutcome.State.SIGNED_IN, null));
            List<SignInOutcome> told = new CopyOnWriteArrayList<>();
            UnichatApp.signInFrom(bridges, told::add).accept(List.of(IG));
            assertEquals(bridges.answer, told);
        } finally {
            bridges.stop();
        }
    }
}
