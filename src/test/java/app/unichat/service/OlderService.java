package app.unichat.service;

import app.unichat.model.Network;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The demo with only the accounts a test gives it, and "Load older chats" saying the plans the test gives it (each for
 * the networks asked about), keeping each question and each load, and the run where the test puts it.
 */
public class OlderService extends ListedService implements OlderChats {
    private volatile List<Plan> plans = List.of();
    private volatile @Nullable Loading loading;
    private final List<Set<Network>> askedPlans = new CopyOnWriteArrayList<>();
    private final List<List<Network>> loads = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile CompletableFuture<Map<Network, Answer>> run = CompletableFuture.completedFuture(Map.of());

    /** The plans from now, in the order they'd run. */
    public void plans(Plan... p) { plans = List.of(p); }

    /** The networks each {@link #plans(Collection)} was asked about, in order. */
    public List<Set<Network>> askedPlans() { return List.copyOf(askedPlans); }

    /** Each list {@link #load} was given, in order. */
    public List<List<Network>> loads() { return List.copyOf(loads); }

    /** Each {@link #load} from now answers {@code r}: a run that goes on, or one that fails. */
    public void runs(CompletableFuture<Map<Network, Answer>> r) { run = r; }

    /** The run is at {@code l} from now (null: none), told. */
    public void tell(@Nullable Loading l) {
        loading = l;
        listeners.forEach(Runnable::run);
    }

    @Override public List<Plan> plans(Collection<Network> inView) {
        askedPlans.add(Set.copyOf(inView));
        return plans.stream().filter(p -> inView.contains(p.network())).toList();
    }

    @Override public boolean hasMore(Collection<Network> inView) { return !plans(inView).isEmpty(); }

    @Override public CompletableFuture<Map<Network, Answer>> load(List<Network> networks) {
        loads.add(List.copyOf(networks));
        return run;
    }

    @Override public @Nullable Loading loading() { return loading; }
    @Override public void addLoadingListener(Runnable l) { listeners.add(l); }
    @Override public void removeLoadingListener(Runnable l) { listeners.remove(l); }
}
