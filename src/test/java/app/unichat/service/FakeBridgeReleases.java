package app.unichat.service;

import app.unichat.api.BridgeReleases;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Bridges' releases a test sets by hand ({@link #set}), each change told to the listeners as the real one does. */
public final class FakeBridgeReleases implements BridgeReleases {
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile List<Outdated> outdated = List.of();
    private final java.util.concurrent.atomic.AtomicInteger settingChanges = new java.util.concurrent.atomic.AtomicInteger();

    /** {@code now} is what's outdated from now; the listeners hear it. */
    public void set(List<Outdated> now) {
        outdated = List.copyOf(now);
        listeners.forEach(Runnable::run);
    }

    public int listening() { return listeners.size(); }

    public int settingChanges() { return settingChanges.get(); }

    @Override public List<Outdated> outdated() { return outdated; }

    @Override public void settingChanged() { settingChanges.incrementAndGet(); }

    @Override public void addListener(Runnable l) { listeners.add(l); }

    @Override public void removeListener(Runnable l) { listeners.remove(l); }
}
