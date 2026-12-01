package app.unichat.service;

import app.unichat.support.SharedSession;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Signs in by itself, through each bridge's own login, what the vault carries and this computer lacks ({@link BridgeAccess#sharedSignIn}). */
public interface SignsInShared {
    /** {@link BridgeAccess#signInShared}. */
    CompletableFuture<List<SignInOutcome>> signIn(List<SharedSession> sessions);

    /** {@link BridgeAccess#sharedSignIns}. */
    List<SignInOutcome> outcomes();
}
