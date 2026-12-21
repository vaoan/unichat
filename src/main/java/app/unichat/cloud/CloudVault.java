package app.unichat.cloud;

import app.unichat.api.CloudSync;

import app.unichat.api.VaultView;

import app.unichat.api.VaultControl;

import app.unichat.settings.Settings;
import app.unichat.support.Errors;
import app.unichat.support.I18n;
import org.jspecify.annotations.Nullable;

import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.CompletableFuture;

/**
 * What Ajustes → Nube → Bóveda does with the vault, through {@link Cloud}: each job on the vault's thread, never alongside
 * a round's vault part or the texts alone, and never waiting for a round's media; the page never sees a key, and a secret
 * given is cleared once used.
 */
public final class CloudVault implements VaultControl {
    private final Cloud cloud;

    CloudVault(Cloud cloud) {
        this.cloud = cloud;
    }

    /** A job that writes the vault's keys or files: never under its old names while another computer switches them. */
    private <T extends @Nullable Object> CompletableFuture<T> writing(Cloud.Job<T> job) {
        return cloud.onWorker(job, true);
    }

    /**
     * A new key for the vault ({@link Vault#rotate}), on the vault's thread: only with the vault open here. This computer
     * then takes it at once, as the others do on their next round; if that fails, its next round does it.
     */
    CompletableFuture<CloudSync.KeyChanged> rotateKey() {
        return writing(dav -> rotate(dav, id -> true));
    }

    /**
     * The same, the new key offered only to the computers in {@code confirmed} (those the person saw listed and said yes
     * to) and this one; any other, one that came after the list included, gets nothing and is named in {@link CloudSync.KeyChanged#refused}.
     */
    @Override
    public CompletableFuture<CloudSync.KeyChanged> rotateKey(java.util.Set<String> confirmed) {
        java.util.Set<String> asked = java.util.Set.copyOf(confirmed);
        return writing(dav -> rotate(dav, asked::contains));
    }

    /**
     * Another computer taken out of the vault and the key changed, in one: a removed computer still holds the key, so
     * only a new one shuts it out of anything new. Kept out first, so it's never offered the new key.
     */
    @Override
    public CompletableFuture<CloudSync.KeyChanged> removeAndChangeKey(String machine, java.util.Set<String> confirmed) {
        java.util.Set<String> asked = java.util.Set.copyOf(confirmed);
        return writing(dav -> {
            Vault.Info before = Vault.info(dav);
            VaultActions.remove(dav, machine);
            try {
                return rotate(dav, id -> !id.equals(machine) && asked.contains(id));
            } catch (IOException | RuntimeException e) {
                // Removed all the same: the person must know whether the key it holds still opens the vault, and never
                // read "kept" when the account can't say it is (the change may have gone through, its answer lost).
                String key = before != null && Vault.at(dav, before) ? "cloud.error.vaultRemovedKeyKept" : "cloud.error.vaultRemovedKeyUnknown";
                throw new IOException(I18n.t(key, Errors.message(e)), e);
            }
        });
    }

    private CloudSync.KeyChanged rotate(Storage dav, java.util.function.Predicate<String> confirmed) throws IOException {
        Vault.Rotated r = withKey(dav, (vault, old) -> {
            VaultPeers peers = VaultPeers.load(vault.info().id());
            String unconfirmed = Settings.get().getString(VaultActions.UNCONFIRMED);
            try {
                // Before the generation rises: an answer lost after it never hides that a new code is to be kept.
                return Vault.rotate(dav, old, Cloud.machine(), peers, confirmed,
                    () -> Settings.get().set(VaultActions.UNCONFIRMED, vault.info().id()));
            } catch (IOException | RuntimeException e) {
                // Taken back before the rise: no new code came of it, so what was to confirm is as it was. The change's
                // own failure is the one told, whatever putting it back does.
                try {
                    if (Vault.at(dav, vault.info())) Settings.get().set(VaultActions.UNCONFIRMED, unconfirmed);
                } catch (RuntimeException f) {
                    e.addSuppressed(f);
                }
                throw e;
            } finally {
                peers.save(); // a computer seen for the first time is pinned, the change done or not
            }
        });
        Arrays.fill(r.vk(), (byte) 0);
        try {
            cloud.openVault(dav).close();
        } catch (IOException | RuntimeException e) {
            System.err.println("Cloud: the vault's new key: " + Errors.message(e)); // the next round takes it
        }
        RecoveryCode code = r.code();
        return new CloudSync.KeyChanged(code == null ? null : code.shown(), r.dropped().stream().map(Enum::name).collect(java.util.stream.Collectors.toSet()), r.left(), r.refused(), r.resealFailed());
    }

    /**
     * The person says {@code machine}'s key, as its slot shows it now, is that computer's (it was set up again): pinned in
     * place of what this computer saw, so the next change of key offers it one. Only with the vault open here, and only a
     * key the vault key sealed.
     */
    @Override
    public CompletableFuture<@Nullable Void> acceptKey(String machine) {
        return cloud.onWorker(dav -> {
            if (!Ids.ours(machine)) throw new IllegalArgumentException("Not a machine id");
            return withKey(dav, (vault, vk) -> {
                VaultSlot slot = Vault.slot(dav, vault.info(), machine);
                byte[] key = slot == null || slot.method() != VaultSlot.Method.COMPUTER ? null : VaultNext.publicKey(slot, vk);
                if (key == null) throw new IOException(I18n.t("cloud.error.vaultNoSuchKey"));
                VaultPeers peers = VaultPeers.load(vault.info().id());
                peers.accept(machine, key);
                peers.save();
                return null;
            });
        });
    }

    /** Another computer's way into the vault taken away, on the vault's thread; this one's own goes by {@link #forgetHere}. */
    @Override
    public CompletableFuture<@Nullable Void> removeComputer(String machine) {
        return writing(dav -> {
            VaultActions.remove(dav, machine);
            return null;
        });
    }

    /**
     * "Volver a sincronizar sin cifrar": the vault this computer holds is gone from the account with nothing saying it was
     * turned off ({@link CloudSync.VaultState#MISSING}), and the person says it was: its hold here forgotten, so the next round
     * is today's plain one. Only in that state: a vault there again is opened or locked as any other.
     */
    @Override
    public CompletableFuture<@Nullable Void> leaveMissingVault() {
        return cloud.onWorker(dav -> {
            try (VaultParts.Round vault = cloud.stateOf(dav)) {
                if (vault.state() != CloudSync.VaultState.MISSING) throw new IOException(I18n.t("cloud.error.vaultStillThere"));
            }
            VaultParts.gone();
            return null;
        });
    }

    /**
     * "Borrar esta bóveda y empezar de nuevo": a vault this computer holds no key for ({@link CloudSync.VaultState#LOCKED})
     * deleted whole, and this computer's hold and "declined" forgotten, so it starts again without one. Nothing in it can
     * be opened again; no mark says it was turned off (that needs its key), so a computer that held it is asked, never
     * sent plain by itself ({@link CloudSync.VaultState#MISSING}). Its file alone goes when its folder won't.
     */
    @Override
    public CompletableFuture<@Nullable Void> deleteLockedVault() {
        return cloud.onWorker(dav -> {
            try (VaultParts.Round vault = cloud.stateOf(dav)) {
                if (vault.state() != CloudSync.VaultState.LOCKED) throw new IOException(I18n.t("cloud.error.vaultNotLocked"));
            }
            try {
                dav.delete(Vault.ROOT);
            } catch (IOException e) {
                dav.delete(Vault.INFO); // no computer finds a vault; the rest is cleared by the next one
            }
            VaultParts.gone();
            return null;
        });
    }

    /**
     * The vault forgotten on this computer, on the vault's thread: its slot deleted, then its hold on the vault here (whether
     * it declined is left as it is). The next round finds it locked; it can be opened again later.
     */
    @Override
    public CompletableFuture<@Nullable Void> forgetHere() {
        return writing(dav -> {
            String held = Settings.get().getString(VaultParts.ID);
            Vault.removeSlot(dav, Cloud.machine());
            VaultParts.forget();
            Settings.get().set(VaultParts.FORGOTTEN, held); // the account's way in doesn't bring it back by itself
            return null;
        });
    }

    /**
     * The vault turned off, on the vault's thread, only with it open here: everything with a plain place back there, read
     * back, and only then the vault deleted ({@link VaultOut}); then this computer's hold on it forgotten, its texts
     * counted as sent plain (they were just copied). A failure before the delete leaves the vault as it was; a folder that
     * won't go once its file did is told apart ({@code vaultLeftovers}: off all the same, cleared by the next vault). The other
     * computers find it gone on their next round and go back to plain by themselves.
     */
    @Override
    public CompletableFuture<@Nullable Void> turnOffVault() {
        return writing(dav -> withKey(dav, (vault, vk) -> {
            synchronized (cloud.texts()) { // TextSync.run's own lock: no text of this computer's goes up halfway through
                boolean whole = VaultOut.run(dav, java.util.Objects.requireNonNull(vault.personal(dav)), vault.info(), vk); // open: the vault
                VaultParts.gone();
                cloud.texts().sentAt(TextSync.PLAIN);
                if (!whole) throw new IOException(I18n.t("cloud.error.vaultLeftovers"));
            }
            return null;
        }));
    }

    /** What Ajustes → Nube → Bóveda shows: the vault as it stands here, its ways in and, open, its computers. */
    @Override
    public CompletableFuture<VaultView> vaultView() {
        return cloud.onWorker(dav -> {
            try (VaultParts.Round vault = cloud.stateOf(dav)) {
                return VaultActions.view(dav, vault);
            }
        });
    }

    /** A new vault, open here; every computer connected to the account opens it by itself. */
    @Override
    public CompletableFuture<@Nullable Void> createVault() {
        return cloud.onWorker(dav -> {
            VaultActions.create(dav);
            return null;
        });
    }

    /**
     * The vault opened here with a way in ({@code secret}: the recovery code as typed, or the password). A
     * secret that opens nothing fails with "wrong" and writes nothing. {@code secret} is cleared once used.
     */
    @Override
    public CompletableFuture<@Nullable Void> openVault(VaultView.Way way, char[] secret) {
        CompletableFuture<@Nullable Void> f = writing(dav -> {
            try (VaultParts.Round here = cloud.stateOf(dav)) {
                VaultActions.open(dav, way, secret, here.state());
            }
            return null;
        });
        var _ = f.whenComplete((r, e) -> Arrays.fill(secret, '\0'));
        return f;
    }

    /** "Seguir sin la bóveda en este equipo" ({@code true}), or taken back. */
    @Override
    public CompletableFuture<@Nullable Void> declineVault(boolean declined) {
        return cloud.onWorker(dav -> {
            VaultActions.decline(declined);
            return null;
        });
    }

    /** A password as one more way in, only with the vault open here; {@code password} is cleared once used. */
    @Override
    public CompletableFuture<@Nullable Void> addPassword(char[] password) {
        CompletableFuture<@Nullable Void> f = writing(dav -> withKey(dav, (vault, vk) -> {
            VaultActions.addPassword(dav, vk, password);
            return null;
        }));
        var _ = f.whenComplete((r, e) -> Arrays.fill(password, '\0'));
        return f;
    }

    /** A new recovery code in place of the old one (which no longer opens it), only with the vault open here. */
    @Override
    public CompletableFuture<String> newRecoveryCode() {
        return writing(dav -> withKey(dav, (vault, vk) -> VaultActions.newRecovery(dav, vk, vault.info())));
    }

    /** This computer's name in the vault changed to {@code name} (one plain line), only with the vault open here. */
    @Override
    public CompletableFuture<@Nullable Void> renameHere(String name) {
        return writing(dav -> withKey(dav, (vault, vk) -> {
            VaultActions.renameHere(dav, vault.info(), vk, name);
            return null;
        }));
    }

    /** The person typed back the groups asked of the latest recovery code: kept. */
    @Override
    public CompletableFuture<@Nullable Void> codeKept() {
        return cloud.onWorker(dav -> {
            VaultActions.codeKept();
            return null;
        });
    }

    @FunctionalInterface
    private interface KeyJob<T extends @Nullable Object> {
        T run(VaultParts.Round vault, byte[] vk) throws IOException;
    }

    /** {@code job} with the vault open here and a copy of its key, cleared after; not open → "the vault isn't open". */
    private <T extends @Nullable Object> T withKey(Storage dav, KeyJob<T> job) throws IOException {
        try (VaultParts.Round vault = cloud.openVault(dav)) {
            if (!vault.open()) throw new IOException(I18n.t("cloud.error.vaultNotOpen"));
            byte[] vk = vault.key();
            try {
                return job.run(vault, vk);
            } finally {
                Arrays.fill(vk, (byte) 0);
            }
        }
    }


    @Override
    public int codeGroups() { return RecoveryCheck.GROUPS; }

    @Override
    public boolean codeMatches(String code, int group, @Nullable String typed) {
        return RecoveryCheck.matches(code, group, typed);
    }
}
