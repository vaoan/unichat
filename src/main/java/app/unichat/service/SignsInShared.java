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
     * This computer's own values now, as their hash ({@link SharedSession#valuesHash}) by account key, handed before the
     * vault's each round: an account signed in here with other values than the vault's takes the vault's.
     */
    void here(java.util.Map<String, String> hashes);
    /** {@link BridgeAccess#sharedSignIns}. */
    List<SignInOutcome> outcomes();

    /**
     * The PIN the person typed for an account waiting for it ({@link SignInOutcome.State#NEEDS_PIN}): submitted only to that
     * login's step, never kept. Completes with how it went: signed in, the PIN refused (NEEDS_PIN again, with why), or failed.
     */
    CompletableFuture<SignInOutcome> submitPin(Network network, String account, String pin);

    /** The person gave up on the PIN: the waiting login is cancelled. */
    CompletableFuture<SignInOutcome> cancelPin(Network network, String account);
}
