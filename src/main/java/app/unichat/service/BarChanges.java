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
 * Tells every window listening that its bars changed: the session's accounts or connection, the disk, a newer Unichat,
 * the work going on ({@link Tasks}), what the other computers have (the session's cloud).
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

    private boolean stopped;

    private final ChatService.Listener onSession = new ChatService.Listener() {
        @Override public void accountsChanged() { tell(); }

        @Override public void connectionChanged(ConnectionState state) { tell(); }
    };
    /**
     * What the disk and the update check, the app's for its whole life, call: holding this weakly, so a session dropped
     * with a window still listening (closed without its view let go) isn't kept by them; one gone takes itself away.
     */
    private final Runnable onDisk;
    private final Consumer<@Nullable Release> onUpdate;

    /** The task bars, followed with the rest. */
    private final Tasks tasks;
    /** The session's cloud, whose rounds read what the other computers have (the phone-link notices), while a window listens. */
    private final GearFollower<app.unichat.api.CloudSync> cloud;

    /** {@code cloud}: the session's cloud now, null for none. */
    BarChanges(ChatService svc, Storage disk, Supplier<AppUpdates> updates, Tasks.Sources work, app.unichat.support.Later later,
               java.time.Clock clock, Supplier<app.unichat.api.@Nullable CloudSync> cloud) {
        this.svc = svc;
        this.disk = disk;
        this.updates = updates;
        this.tasks = new Tasks(work, later, clock, this::tell);
        this.cloud = new GearFollower<>(cloud, app.unichat.api.CloudSync::addListener, app.unichat.api.CloudSync::removeListener,
                this::tell);
        onDisk = new Weakly(this, disk::removeListener);
        onUpdate = new Weakly(this, w -> updates.get().removeListener(w));
    }

    Tasks tasks() { return tasks; }

    /** {@code window} hears each change with {@code l} from now, or nothing more with null. */
    synchronized void listen(String window, @Nullable Runnable l) {
        if (stopped) return; // a stopped thing refuses what comes after: its session ended
        if (l == null) listening.remove(window);
        else listening.put(window, l);
        cloud.listening(window, l != null);
        if (listening.isEmpty()) unfollow();
        else if (followed == null) follow();
    }

    /** No window hears anything more, nor will. */
    synchronized void stop() {
        stopped = true;
        listening.clear();
        unfollow();
        cloud.stop();
    }

    private void follow() {
        AppUpdates u = updates.get();
        followed = u;
        svc.addListener(onSession);
        disk.addListener(onDisk);
        u.addListener(onUpdate);
        tasks.follow();
    }

    private void unfollow() {
        AppUpdates u = followed;
        if (u == null) return;
        followed = null;
        // Each let go though another fails: the update check across a connection already closed can't be told.
        quietly("The bars", () -> svc.removeListener(onSession));
        quietly("The bars", () -> disk.removeListener(onDisk));
        quietly("The bars", () -> u.removeListener(onUpdate));
        tasks.unfollow();
    }

    /** Runs {@code leave}, what {@code who} stops following; one across a connection already closed is only said, never thrown. */
    static void quietly(String who, Runnable leave) {
        try {
            leave.run();
        } catch (RuntimeException e) {
            System.err.println(who + " couldn't stop following: " + e.getClass().getSimpleName());
        }
    }

    /** A listener holding its {@link BarChanges} weakly: once that's gone, the next call takes it away from where it was. */
    private static final class Weakly implements Runnable, Consumer<@Nullable Release> {
        private final java.lang.ref.WeakReference<BarChanges> of;
        private final Consumer<Weakly> leave;

        Weakly(BarChanges of, Consumer<Weakly> leave) {
            this.of = new java.lang.ref.WeakReference<>(of);
            this.leave = leave;
        }

        @Override public void run() {
            BarChanges b = of.get();
            if (b == null) leave.accept(this);
            else b.tell();
        }

        @Override public void accept(@Nullable Release r) { run(); }
    }

    /** The session, and so its cloud, is another now: that one is heard, and every window told. */
    void sessionChanged() {
        cloud.sourceChanged();
        tell();
    }

    /** Every window listening is told its bars changed. */
    void tell() {
        listening.values().forEach(Runnable::run);
    }
}
