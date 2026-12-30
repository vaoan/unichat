package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.SharedSession;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo with a bridge's access: no login API, and the shared sign-ins a test gives it ({@link #outcomes}); each batch
 * handed to {@link #signInShared} kept in {@link #asked} and answered with {@link #answer}; each PIN typed kept in
 * {@link #pins} ("network account pin") and answered signed in, each PIN given up in {@link #cancelled}.
 */
public class BridgeDemo extends MockChatService implements BridgeAccess {
    public final List<List<SharedSession>> asked = new CopyOnWriteArrayList<>();
    /** Each set of keys the vault carried, as handed before its accounts. */
    public final List<java.util.Set<String>> vaultCarried = new CopyOnWriteArrayList<>();
    /** What each round handed as this computer's own values (its working sessions). */
    public final List<List<SharedSession>> hereHanded = new CopyOnWriteArrayList<>();
    /** Each call to the sign-in, in order: "here", "carried" or "signIn". */
    public final List<String> signInCalls = new CopyOnWriteArrayList<>();
    public final List<String> pins = new CopyOnWriteArrayList<>();
    /** Each hand-over of Telegram the core gave the sign-ins. */
    public final List<Handover> handedOver = new CopyOnWriteArrayList<>();
    public final List<String> cancelled = new CopyOnWriteArrayList<>();
    public volatile List<SignInOutcome> outcomes = List.of();
    public volatile List<SignInOutcome> answer = List.of();
    /** The bridge's own sign-in every network has here; none (the bot chat) unless a test gives one. */
    public volatile app.unichat.api.@Nullable BridgeSignIn signIn;

    @Override public app.unichat.api.@Nullable BridgeSignIn bridgeLogin(Network n) { return signIn; }
    @Override public void prepareBridge(Network n) throws Exception {
        // nothing to prepare in the demo
    }
    /** Each network whose login was told finished. */
    private final List<Network> finished = new CopyOnWriteArrayList<>();

    /** The login step a sign-in by itself left for the person ({@link SignsInShared#leftAt}); null: none. */
    public volatile app.unichat.api.BridgeSignIn.@Nullable Step left;
    /** What the person typed at each step, as the core was told it: network, step id, the next step's id. */
    public final List<String> answered = new CopyOnWriteArrayList<>();
    /** Each network whose sign-in let go of the step left for it, in order. */
    public final List<Network> leftGone = new CopyOnWriteArrayList<>();

    /** Each network whose login was told finished, in order. */
    public List<Network> finished() { return List.copyOf(finished); }

    @Override public void loginFinished(Network n) {
        finished.add(n);
    }
    @Override public CompletableFuture<List<DiscordGuild>> discordGuilds() { return CompletableFuture.completedFuture(List.of()); }
    @Override public CompletableFuture<Void> setDiscordGuildBridged(String guildId, boolean bridged) { return CompletableFuture.completedFuture(null); }

    @Override
    public SignsInShared sharedSignIn() {
        return new SignsInShared() {
            @Override
            public CompletableFuture<List<SignInOutcome>> signIn(List<SharedSession> sessions) {
                signInCalls.add("signIn");
                asked.add(List.copyOf(sessions));
                return CompletableFuture.completedFuture(answer);
            }

            @Override
            public void carried(java.util.Set<String> keys) {
                signInCalls.add("carried");
                vaultCarried.add(keys);
            }

            @Override
            public void here(List<SharedSession> mine) {
                signInCalls.add("here");
                hereHanded.add(mine);
            }

            @Override
            public List<SignInOutcome> outcomes() { return outcomes; }

            @Override
            public CompletableFuture<SignInOutcome> submitPin(Network network, String account, String pin) {
                pins.add(network + " " + account + " " + pin);
                return CompletableFuture.completedFuture(new SignInOutcome(network, account, SignInOutcome.State.SIGNED_IN, null));
            }

            @Override
            public CompletableFuture<SignInOutcome> cancelPin(Network network, String account) {
                cancelled.add(network + " " + account);
                return CompletableFuture.completedFuture(new SignInOutcome(network, account, SignInOutcome.State.FAILED, null));
            }

            @Override
            public void handOver(Handover h) {
                handedOver.add(h);
            }

            @Override
            public app.unichat.api.BridgeSignIn.@Nullable Step leftAt(Network n) {
                return n == Network.TELEGRAM ? left : null;
            }

            @Override
            public void leftGone(Network n) {
                leftGone.add(n);
            }

            @Override
            public void answered(Network n, app.unichat.api.BridgeSignIn.Step step, Map<String, String> values,
                                 app.unichat.api.BridgeSignIn.Step next) {
                answered.add(n + " " + step.stepId() + " " + values.keySet() + " " + next.stepId());
            }
        };
    }
}
