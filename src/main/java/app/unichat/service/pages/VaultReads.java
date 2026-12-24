package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.VaultView;
import app.unichat.support.Errors;
import org.jspecify.annotations.Nullable;

/**
 * The vault as last read ({@code VaultControl.vaultView}), which the cloud page draws: only the last read asked lands,
 * so an older answer never draws over a newer one, and a step a window begun since is drawn instead of the page anyway.
 * Read when nothing was read yet, when the cloud says the vault's state changed, or when something done asks.
 */
final class VaultReads {
    private int asked; // guarded by this
    private boolean reading; // guarded by this
    private @Nullable VaultView view; // guarded by this
    private @Nullable String unreadable; // guarded by this
    /** Why turning the vault off ended as it did, said while the vault stays in {@link #noticeFor}. */
    private @Nullable String notice; // guarded by this
    private CloudSync.@Nullable VaultState noticeFor; // guarded by this

    /** Nothing read any more (another account): a read on its way lands nowhere, and the next draw reads afresh. */
    synchronized void forget() {
        asked++;
        reading = false;
        view = null;
        unreadable = null;
        notice = null;
        noticeFor = null;
    }

    /** The vault as last read, or null before the first read landed. */
    synchronized @Nullable VaultView view() { return view; }

    /** Why the last read failed, or null. */
    synchronized @Nullable String unreadable() { return unreadable; }

    /** What was said of the vault's last change, while it's still about the state the vault is in. */
    synchronized @Nullable String notice() {
        VaultView v = view;
        return v != null && v.state() == noticeFor ? notice : null;
    }

    /** {@code why} is said while the vault stays {@code state}. */
    synchronized void notice(String why, CloudSync.VaultState state) {
        notice = why;
        noticeFor = state;
    }

    /** Reads the vault again; once the answer lands (if no later read was asked meanwhile), {@code changed} runs. */
    void read(CloudSync cloud, Runnable changed) {
        int mine;
        synchronized (this) {
            mine = ++asked;
            reading = true;
        }
        var _ = cloud.vault().vaultView().whenComplete((v, err) -> {
            synchronized (this) {
                if (mine != asked) return; // a later read was asked: its answer draws
                reading = false;
                if (err != null) unreadable = Errors.message(Errors.unwrap(err));
                else {
                    view = v;
                    unreadable = null;
                }
            }
            changed.run();
        });
    }

    /** Reads when nothing was read yet, or the cloud says the vault isn't as read; nothing while a read is on its way. */
    void readIfStale(CloudSync cloud, Runnable changed) {
        CloudSync.Status s = cloud.status();
        boolean stale;
        synchronized (this) {
            VaultView v = view;
            stale = !reading && (v == null ? unreadable == null : s.connected() && s.vault() != v.state());
        }
        if (stale) read(cloud, changed);
    }
}
