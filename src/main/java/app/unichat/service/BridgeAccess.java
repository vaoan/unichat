package app.unichat.service;

import app.unichat.api.BridgeSignIn;

import app.unichat.model.Network;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** What a {@link ChatService} backed by mautrix bridges adds: direct access to a bridge. The demo service has none. */
public interface BridgeAccess {
    /** A Discord server ("guild") the account is in; {@code bridged}: its messages come into Unichat. */
    record DiscordGuild(String id, String name, boolean bridged) {}

    /**
     * The bridge's own login API for {@code n} (dynamic login: the bridge says which methods and steps it has),
     * or null when only the bot chat can be used (external servers). Call {@link #prepareBridge} first.
     */
    @Nullable BridgeSignIn bridgeLogin(Network n);

    /** Installs and starts {@code n}'s bridge when the local server provides it. Blocking. */
    void prepareBridge(Network n) throws Exception; // NOPMD: SignatureDeclareThrowsException, passes on what BridgeProvisioner throws

    /** After a login through the bridge's API: refresh that network's accounts. */
    void loginFinished(Network n);

    /** The Discord servers of the signed-in account, asked to the bridge bot. */
    CompletableFuture<List<DiscordGuild>> discordGuilds();

    /**
     * Bridges a Discord server (its channels appear as people write in them) or stops bridging it. Not {@code
     * --entire}: that would create a room for every channel of the server at once.
     */
    CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged);

    /** Archived Discord servers' rooms, removed in time or at once; null without a Discord bridge. */
    default @Nullable DiscordArchive discordArchive() { return null; }

    /** What signs in by itself, through each bridge's own login, the accounts the vault carries and this computer lacks. */
    SignsInShared sharedSignIn();

    /**
     * Signs in by itself every cookie/token account of {@code sessions} (what the vault carries) that this computer lacks;
     * one at a time, after any asked before. Completes with how each one tried ended; an account already here, a device
     * network or Google Messages is left alone and not in it.
     */
    default CompletableFuture<List<SignInOutcome>> signInShared(List<SharedSession> sessions) {
        return sharedSignIn().signIn(sessions);
    }

    /** The latest outcome of each account signed in by itself in this session; {@code accountsChanged} is told on each change. */
    default List<SignInOutcome> sharedSignIns() {
        return sharedSignIn().outcomes();
    }
}
