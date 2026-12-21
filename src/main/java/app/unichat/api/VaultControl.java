package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.concurrent.CompletableFuture;

/** What the person does with the cloud's vault: open it, change its key, its computers, its ways in. */
public interface VaultControl {
    CompletableFuture<CloudSync.KeyChanged> rotateKey(java.util.Set<String> confirmed);

    CompletableFuture<CloudSync.KeyChanged> removeAndChangeKey(String machine, java.util.Set<String> confirmed);

    CompletableFuture<@Nullable Void> acceptKey(String machine);

    CompletableFuture<@Nullable Void> removeComputer(String machine);

    CompletableFuture<@Nullable Void> leaveMissingVault();

    CompletableFuture<@Nullable Void> deleteLockedVault();

    CompletableFuture<@Nullable Void> forgetHere();

    CompletableFuture<@Nullable Void> turnOffVault();

    CompletableFuture<VaultView> vaultView();

    CompletableFuture<@Nullable Void> createVault();

    CompletableFuture<@Nullable Void> openVault(VaultView.Way way, char[] secret);

    CompletableFuture<@Nullable Void> declineVault(boolean declined);

    CompletableFuture<@Nullable Void> addPassword(char[] password);

    CompletableFuture<String> newRecoveryCode();

    CompletableFuture<@Nullable Void> renameHere(String name);

    CompletableFuture<@Nullable Void> codeKept();

    /** How many groups a recovery code has. */
    int codeGroups();

    /** Whether {@code typed} is group {@code group} (from 1) of {@code code}, however it was typed: the person kept it. */
    boolean codeMatches(String code, int group, @Nullable String typed);
}
