package app.unichat.service;

import app.unichat.api.Core;
import app.unichat.api.Preferences;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Tells every window listening that its settings page would draw differently: a preference changed (from any window,
 * or from the cloud), an account came or went, a step moved on, a job went further. Changes in a row are told once, {@link #PAUSE_MS} after the
 * first. The preferences are followed only while a window listens, so they never hold a window gone.
 */
final class SettingsChanges {
    /** How long changes are gathered before windows are told. */
    static final long PAUSE_MS = 100;

    private final Map<String, Runnable> listening = new ConcurrentHashMap<>();
    private final Later later;
    private final @Nullable ChatService accountsOf;
    private @Nullable Preferences followed;
    private boolean pending;
    /**
     * What hears {@link #followed}, holding this weakly: the preferences are the core's and outlive every session, and
     * held its views (and its service) while a window listened, ended or not. One instance a follow: removeListener
     * takes away what addListener added. Guarded by this.
     */
    private @Nullable Consumer<@Nullable String> onPreference;
    private final ChatService.Listener onAccounts = new ChatService.Listener() {
        @Override public void accountsChanged() { tell(); }
    };

    /** Told when a preference changes. */
    SettingsChanges(Later later) {
        this(later, null);
    }

    /** Told when a preference changes, or {@code accountsOf}'s accounts do. */
    SettingsChanges(Later later, @Nullable ChatService accountsOf) {
        this.later = later;
        this.accountsOf = accountsOf;
    }

    /** {@code window} hears each change with {@code l} from now, or nothing more with null. */
    synchronized void listen(String window, @Nullable Runnable l) {
        if (l == null) listening.remove(window);
        else listening.put(window, l);
        if (listening.isEmpty()) unfollow();
        else if (followed == null) follow();
    }

    /** Whether {@code window} hears the changes now (its settings are open). */
    synchronized boolean listens(String window) { return listening.containsKey(window); }

    /** Something changed: every window listening hears it once the pause is over. */
    synchronized void tell() {
        if (pending || listening.isEmpty()) return;
        pending = true;
        var _ = later.after(PAUSE_MS, this::told);
    }

    /** No window hears anything more. */
    synchronized void stop() {
        listening.clear();
        unfollow();
    }

    private void told() {
        synchronized (this) {
            pending = false;
        }
        listening.values().forEach(Runnable::run);
    }

    private void follow() {
        Preferences p = Core.preferences();
        followed = p;
        Consumer<@Nullable String> heard = app.unichat.support.WeakListener.<SettingsChanges, @Nullable String>one(this,
                (s, key) -> s.tell(), p::removeListener);
        onPreference = heard;
        p.addListener(heard);
        if (accountsOf != null) accountsOf.addListener(onAccounts);
    }

    private void unfollow() {
        Preferences p = followed;
        if (p == null) return;
        followed = null;
        Consumer<@Nullable String> heard = onPreference;
        onPreference = null;
        if (heard != null) p.removeListener(heard);
        if (accountsOf != null) accountsOf.removeListener(onAccounts);
    }
}
