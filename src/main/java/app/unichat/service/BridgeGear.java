package app.unichat.service;

import app.unichat.api.BridgeReleases;
import app.unichat.api.Core;
import org.jspecify.annotations.Nullable;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bridges' releases on the rail's gear ({@link RailViews}): {@link Core#bridgeReleases} heard only while a window
 * listens to its list, each change told as the list changing, so the "!" comes and goes with it.
 */
final class BridgeGear implements WindowFollower {
    private final Set<String> listening = ConcurrentHashMap.newKeySet();
    /** What hears the releases: one instance, so removeListener takes away what addListener added. */
    private final Runnable changed;
    private @Nullable BridgeReleases followed; // guarded by this

    BridgeGear(Runnable changed) {
        this.changed = changed;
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

    private void follow() {
        BridgeReleases want = listening.isEmpty() ? null : Core.bridgeReleases();
        BridgeReleases was = followed;
        if (want == was) return;
        if (was != null) was.removeListener(changed);
        followed = want;
        if (want != null) want.addListener(changed);
    }
}
