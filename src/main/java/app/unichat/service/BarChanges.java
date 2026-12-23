package app.unichat.service;

import app.unichat.api.AppUpdates;
import app.unichat.api.Release;
import app.unichat.model.ConnectionState;
import app.unichat.support.Storage;
import org.jspecify.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Tells every window listening that its bars changed: the session's accounts or connection, the disk, a newer Unichat.
 * It follows those only while a window listens, so a session, the disk and the update check never hold windows gone.
 * Told on the thread that saw the change.
 */
final class BarChanges {
    private final Map<String, Runnable> listening = new ConcurrentHashMap<>();
    private final ChatService svc;
    private final Storage disk;
    private final Supplier<AppUpdates> updates;
    /** The update check followed while a window listens (the one there was then): null while none listens. */
    private @Nullable AppUpdates followed;

    private final ChatService.Listener onSession = new ChatService.Listener() {
        @Override public void accountsChanged() { tell(); }

        @Override public void connectionChanged(ConnectionState state) { tell(); }
    };
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeListener takes away what addListener added
    private final Runnable onDisk = this::tell;
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeListener takes away what addListener added
    private final Consumer<@Nullable Release> onUpdate = r -> tell();

    BarChanges(ChatService svc, Storage disk, Supplier<AppUpdates> updates) {
        this.svc = svc;
        this.disk = disk;
        this.updates = updates;
    }

    /** {@code window} hears each change with {@code l} from now, or nothing more with null. */
    synchronized void listen(String window, @Nullable Runnable l) {
        if (l == null) listening.remove(window);
        else listening.put(window, l);
        if (listening.isEmpty()) unfollow();
        else if (followed == null) follow();
    }

    /** No window hears anything more. */
    synchronized void stop() {
        listening.clear();
        unfollow();
    }

    private void follow() {
        AppUpdates u = updates.get();
        followed = u;
        svc.addListener(onSession);
        disk.addListener(onDisk);
        u.addListener(onUpdate);
    }

    private void unfollow() {
        AppUpdates u = followed;
        if (u == null) return;
        followed = null;
        svc.removeListener(onSession);
        disk.removeListener(onDisk);
        u.removeListener(onUpdate);
    }

    private void tell() {
        listening.values().forEach(Runnable::run);
    }
}
