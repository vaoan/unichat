package app.unichat.matrix;

import app.unichat.bridge.BridgeStates;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** An account as its bridge reports it live ({@link BridgeProtocol#liveAccount}), as the accounts list shows it. */
class LiveAccountTest {
    private static final long NOW = 10_000_000;
    /** What mautrix-discord v0.7.7 reported from 2026-12-23 12:15, when Discord's edge refused its client. */
    private static final String REFUSED = "HTTP 403 Forbidden, {\"message\": \"internal network error\", \"code\": 40333}";

    private static BridgeStates.State state(String event, String message, long since) {
        return new BridgeStates.State("discord", "9", "yo", event, message.isEmpty() ? "" : "dc-unknown-websocket-error", message, since);
    }

    @Test
    void discordRefusingTheBridgeIsAnErrorThatSaysSoAtOnce() {
        for (String event : new String[] {"TRANSIENT_DISCONNECT", "CONNECTING", "UNKNOWN_ERROR"}) {
            Account a = BridgeProtocol.liveAccount(Network.DISCORD, "yo", state(event, REFUSED, NOW - 2_000), NOW);
            assertEquals(AccountStatus.ERROR, a.status(), event + ": not a drop that heals, even a brief one");
            assertEquals(I18n.t("account.state.refused", "Discord"), a.detail(), event);
            assertEquals("discord:9", a.id());
            assertEquals("yo", a.label());
        }
    }

    @Test
    void aDropOrAnotherErrorIsWhatItWas() {
        Account brief = BridgeProtocol.liveAccount(Network.DISCORD, "yo", state("TRANSIENT_DISCONNECT", "", NOW - 2_000), NOW);
        assertEquals(AccountStatus.CONNECTED, brief.status());
        assertEquals(I18n.t("account.state.connected"), brief.detail());
        Account other = BridgeProtocol.liveAccount(Network.DISCORD, "yo",
                state("TRANSIENT_DISCONNECT", "HTTP 502 Bad Gateway, upstream", NOW - 120_000), NOW);
        assertEquals(AccountStatus.CONNECTING, other.status());
        assertEquals(I18n.t("account.state.connecting"), other.detail());
    }

    @Test
    void onlyDiscordsRefusalIsReadSo() {
        BridgeStates.State other = new BridgeStates.State("slack", "9", "yo", "TRANSIENT_DISCONNECT", "", REFUSED, NOW - 2_000);
        assertEquals(AccountStatus.CONNECTED, BridgeProtocol.liveAccount(Network.SLACK, "yo", other, NOW).status());
    }

    @Test
    void aClosedSessionStillAsksForANewLogin() {
        Account a = BridgeProtocol.liveAccount(Network.DISCORD, "yo", state("BAD_CREDENTIALS", REFUSED, NOW), NOW);
        assertEquals(AccountStatus.NEEDS_LOGIN, a.status());
    }
}
