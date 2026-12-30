package app.unichat.service;

import app.unichat.model.Network;
import app.unichat.support.SharedSession;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Signs in by itself, through each bridge's own login, what the vault carries and this computer lacks ({@link BridgeAccess#sharedSignIn}). */
public interface SignsInShared {
    /** {@link BridgeAccess#signInShared}. */
    CompletableFuture<List<SignInOutcome>> signIn(List<SharedSession> sessions);

    /**
     * The keys ({@link SharedSession#key}) of every account the vault carries now, handed before them each round: what
     * this keeps of an account no longer among them (when a failure of it goes again) is let go.
     */
    void carried(java.util.Set<String> keys);

    /**
     * This computer's own working sessions as the round read them, handed before the vault's each round: an account
     * signed in here with another session than the vault's takes the vault's.
     */
    void here(List<SharedSession> mine);
    /** {@link BridgeAccess#sharedSignIns}. */
    List<SignInOutcome> outcomes();

    /**
     * The PIN the person typed for an account waiting for it ({@link SignInOutcome.State#NEEDS_PIN}): submitted only to that
     * login's step, never kept. Completes with how it went: signed in, the PIN refused (NEEDS_PIN again, with why), or failed.
     */
    CompletableFuture<SignInOutcome> submitPin(Network network, String account, String pin);

    /** The person gave up on the PIN: the waiting login is cancelled. */
    CompletableFuture<SignInOutcome> cancelPin(Network network, String account);

    /**
     * Telegram, whose session no computer may carry to another (each one is its own device): from now on, a computer
     * without it asks one with it through {@code h}'s box, and one with it lets in what its other computers ask.
     */
    default void handOver(Handover h) { /* a service without bridges has nothing to hand over */ }

    /**
     * The login step a sign-in of {@code n} by itself left for the person (Telegram's two-step password, after another
     * computer let this one in): {@code n}'s sign-in opens there, so only that is typed; null when none is left. Handed over
     * once: the sign-in after it (cancelled, refused or closed) starts afresh.
     */
    default app.unichat.api.BridgeSignIn.@org.jspecify.annotations.Nullable Step leftAt(Network n) { return null; }

    /**
     * The sign-in that opened at {@link #leftAt}'s step let it go (closed, cancelled, or the bridge no longer had it): a
     * line waiting for it says the sign-in starts again, its code asked again.
     */
    default void leftGone(Network n) { /* nothing left without bridges */ }

    /**
     * What the person typed at {@code asked} of {@code n}'s sign-in ({@code values}, by field id), and the step it led to:
     * Telegram's two-step password, once Telegram took it, is kept sealed in the vault for the person's other computers
     * (only while this computer holds the vault).
     * Nothing else is kept; nothing is logged.
     */
    default void answered(Network n, app.unichat.api.BridgeSignIn.Step asked, java.util.Map<String, String> values,
                          app.unichat.api.BridgeSignIn.Step next) { /* nothing kept without bridges */ }
}
