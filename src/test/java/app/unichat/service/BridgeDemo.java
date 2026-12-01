package app.unichat.service;

import app.unichat.login.BridgeLogin;
import app.unichat.model.Network;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo with a bridge's access: no login API, and the shared sign-ins a test gives it ({@link #outcomes}), each
 * batch handed to {@link #signInShared} kept in {@link #asked} and answered with {@link #answer}.
 */
public class BridgeDemo extends MockChatService implements BridgeAccess {
    public final List<List<SharedSession>> asked = new CopyOnWriteArrayList<>();
    public volatile List<SignInOutcome> outcomes = List.of();
    public volatile List<SignInOutcome> answer = List.of();

    @Override public @Nullable BridgeLogin bridgeLogin(Network n) { return null; }
    @Override public void prepareBridge(Network n) {
        // nothing to prepare in the demo
    }
    @Override public void loginFinished(Network n) {
        // nothing to read again in the demo
    }
    @Override public CompletableFuture<List<DiscordGuild>> discordGuilds() { return CompletableFuture.completedFuture(List.of()); }
    @Override public CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged) { return CompletableFuture.completedFuture(null); }

    @Override
    public SignsInShared sharedSignIn() {
        return new SignsInShared() {
            @Override
            public CompletableFuture<List<SignInOutcome>> signIn(List<SharedSession> sessions) {
                asked.add(List.copyOf(sessions));
                return CompletableFuture.completedFuture(answer);
            }

            @Override
            public List<SignInOutcome> outcomes() { return outcomes; }
        };
    }
}
