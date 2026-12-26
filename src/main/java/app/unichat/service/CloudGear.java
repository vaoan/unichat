package app.unichat.service;

import app.unichat.api.CloudSync;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * The cloud on the rail's gear ({@link RailViews}): the session's cloud heard only while a window listens to its list,
 * each change told as the list changing, so the gear's round and words follow it. Nobody listening, or no cloud,
 * nothing is heard.
 */
final class CloudGear implements WindowFollower {
    private final Supplier<@Nullable CloudSync> cloud;
    private final Set<String> listening = ConcurrentHashMap.newKeySet();
    /** What hears the cloud: one instance, so removeListener takes away what addListener added. */
    private final Runnable onCloud;
    private @Nullable CloudSync followed; // guarded by this

    CloudGear(Supplier<@Nullable CloudSync> cloud, Runnable changed) {
        this.cloud = cloud;
        this.onCloud = changed;
    }

    @Override
    public synchronized void listening(String window, boolean on) {
        if (on) listening.add(window);
        else listening.remove(window);
        follow();
    }

    @Override
    public synchronized void stop() {
        listening.clear();
        follow();
    }

    /** The session (and so its cloud) changed: the new one is heard instead. */
    synchronized void sessionChanged() {
        follow();
    }

    private void follow() {
        CloudSync want = listening.isEmpty() ? null : cloud.get();
        CloudSync was = followed;
        if (want == was) return;
        if (was != null) was.removeListener(onCloud);
        followed = want;
        if (want != null) want.addListener(onCloud);
    }
}
