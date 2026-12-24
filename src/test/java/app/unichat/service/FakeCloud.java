package app.unichat.service;

import app.unichat.api.CloudSync;
import app.unichat.api.Computer;
import app.unichat.api.VaultControl;
import app.unichat.api.VaultView;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * A cloud whose status the test sets and tells; each round asked ("sync", "verify") counted and answered when the test
 * says. Its vault only answers what it is ({@link #vaultViews}, none by default); anything else asked of it fails the test.
 */
public final class FakeCloud implements CloudSync {
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private volatile Status status = Status.OFF;
    /** The other computers, as their files say (none until a test gives some). */
    public volatile List<Computer> computers = List.of();
    private volatile CompletableFuture<Status> round = new CompletableFuture<>();
    private volatile Supplier<CompletableFuture<VaultView>> views = () -> CompletableFuture.completedFuture(VaultView.NONE);
    private final VaultControl vault = (VaultControl) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
            new Class<?>[] {VaultControl.class}, (p, m, args) -> {
                if ("vaultView".equals(m.getName())) return views.get();
                throw new UnsupportedOperationException("a fake cloud's vault only says what it is: " + m.getName());
            });

    /** Each look at the vault answers what {@code s} gives from now. */
    public void vaultViews(Supplier<CompletableFuture<VaultView>> s) { views = s; }

    /** The status is {@code s} from now, told to whoever listens. */
    public void status(Status s) {
        status = s;
        listeners.forEach(Runnable::run);
    }

    /** How many listen now. */
    public int listening() { return listeners.size(); }

    /** Each round asked, in order. */
    public List<String> asked() { return asked; }

    /** The round asked last ends. */
    public void roundDone() { round.complete(status); }

    @Override public Status status() { return status; }

    @Override public VaultState vaultState() { return VaultState.NONE; }

    @Override public void addListener(Runnable r) { listeners.add(r); }

    @Override public void removeListener(Runnable r) { listeners.remove(r); }

    @Override public CompletableFuture<Status> syncNow() { return asked("sync"); }

    @Override public CompletableFuture<Status> verifyNow() { return asked("verify"); }

    @Override public CompletableFuture<Void> textsNow() { return CompletableFuture.completedFuture(null); }

    @Override public List<Computer> computers() { return computers; }

    @Override public VaultControl vault() { return vault; }

    private CompletableFuture<Status> asked(String what) {
        asked.add(what);
        round = new CompletableFuture<>();
        return round;
    }
}
