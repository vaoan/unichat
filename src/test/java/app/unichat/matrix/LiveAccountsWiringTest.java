package app.unichat.matrix;

import app.unichat.bridge.BridgeStates;
import app.unichat.model.Account;
import app.unichat.model.AccountStatus;
import app.unichat.model.Network;
import app.unichat.support.I18n;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The accounts list the windows draw takes each live account as {@link BridgeProtocol#liveAccount} reads it. */
class LiveAccountsWiringTest {
    private static final String ME = "@me:example.org";

    @AfterEach
    void stop() {
        BridgeAccounts.provisioner = null;
    }

    @Test
    void discordRefusingTheBridgeShowsInTheAccountsList() throws Exception {
        BridgeStates states = new BridgeStates();
        long now = BridgeStates.now();
        states.record("discord", MatrixClient.JSON.readTree("{\"state_event\":\"TRANSIENT_DISCONNECT\",\"remote_id\":\"9\","
                + "\"remote_name\":\"yo\",\"error\":\"dc-unknown-websocket-error\",\"message\":\"HTTP 403 Forbidden, "
                + "{\\\"message\\\": \\\"internal network error\\\", \\\"code\\\": 40333}\"}"), now);
        BridgeAccounts.provisioner = new BridgeProvisioner() {
            @Override public void ensure(Network n) { /* nothing to start */ }
            @Override public BridgeStates states() { return states; }
        };
        MatrixCore core = new MatrixCore(new MatrixClient("http://127.0.0.1:9", "tok"), new SyncProcessor(ME), ME, "example.org", "tok");
        BotChat bots = new BotChat(core, new MessageSender(core, new MediaDownloader(core.client, core.io)));
        List<Account> discord = new BridgeAccounts(core, bots, new DiscordServers(core, bots, List::of)).accounts().stream()
                .filter(a -> a.network() == Network.DISCORD).toList();
        assertEquals(1, discord.size(), discord::toString);
        assertEquals(AccountStatus.ERROR, discord.get(0).status());
        assertEquals(I18n.t("account.state.refused", "Discord"), discord.get(0).detail());
        assertEquals("yo", discord.get(0).label());
    }
}
