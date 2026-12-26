package app.unichat.update;

import app.unichat.api.BridgeReleases;
import app.unichat.api.Release;
import app.unichat.settings.Settings;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Asks GitHub, about once a day ({@link DailyLook}, with "Check for updates" on), for the latest release of each
 * bridge installed here, and says which are behind it ({@link BridgePolicy}). Only told, never downloaded nor installed.
 * Each repository is asked once a round (Instagram and Messenger share mautrix/meta); what it said is kept in
 * {@code app.update.bridge.<name>.*} (this machine only), so a restart shows it without asking. A failed or malformed
 * answer changes nothing kept and shows nothing new; a round where no answer was read isn't stamped, so the next hourly
 * look asks again. What's installed is read again at every look, so a bridge brought up to date stops being told.
 */
public final class BridgeChecker implements BridgeReleases {
    static final String LAST_CHECK = "app.update.bridges.lastCheck";
    static final String KNOWN = "app.update.bridge.";
    private static final BridgeChecker INSTANCE = new BridgeChecker();

    private final Fetcher fetcher;
    private final DailyLook look;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Supplier<List<Installed>> installed;
    /** What's told now: worked out on the worker, read by every window's rail as often as it's drawn. */
    private volatile List<Outdated> shown = List.of();

    /** What answers GitHub's call for a repository: the body, or an exception. */
    @FunctionalInterface
    interface Fetcher { String fetch(String repo) throws Exception; } // NOPMD: SignatureDeclareThrowsException, a callback: GitHub's call or a test's answer, failing as they do

    private BridgeChecker() { this(System::currentTimeMillis, repo -> GitHubLatest.fetch(GitHubLatest.of(repo)), List::of); }

    @SuppressFBWarnings(value = "SING_SINGLETON_HAS_NONPRIVATE_CONSTRUCTOR", justification = "package-private for the tests, which give a clock, a fetcher and the bridges installed")
    BridgeChecker(LongSupplier clock, Fetcher fetcher, Supplier<List<Installed>> installed) {
        this.fetcher = fetcher;
        this.installed = installed;
        this.look = new DailyLook("bridge-check", clock, LAST_CHECK, this::check, this::refresh);
    }

    public static BridgeChecker get() { return INSTANCE; }

    /** Starts the daily look at the bridges {@code installed} says are here (the real app only). Again: nothing more. */
    public synchronized void start(Supplier<List<Installed>> installed) {
        if (look.started()) return;
        this.installed = installed;
        look.start();
    }

    Consumer<Boolean> listenToSeen() { return look.listenToSeen(); }

    /** One look (the hourly one too), on the worker; the future completes when it's done. */
    CompletableFuture<Void> tick() { return look.tick(); }

    /** Completes when everything queued on the worker so far is done. */
    CompletableFuture<Void> idle() { return look.idle(); }

    @Override public List<Outdated> outdated() { return shown; }

    @Override
    public void settingChanged() {
        look.execute(() -> {
            refresh();
            if (look.started()) look.checkIfDue();
        });
    }

    @Override public void addListener(Runnable l) { listeners.add(l); }

    @Override public void removeListener(Runnable l) { listeners.remove(l); }

    /** One round: each installed bridge's repository asked once; on the worker. */
    private void check() {
        Settings s = Settings.get();
        Map<String, @Nullable Release> byRepo = new HashMap<>();
        boolean answered = false;
        for (Installed i : installed.get()) {
            if (!BridgePolicy.repo(i.repo())) continue;
            if (!byRepo.containsKey(i.repo())) byRepo.put(i.repo(), ask(i.repo()));
            Release r = byRepo.get(i.repo());
            if (r == null) continue;
            answered = true;
            s.set(KNOWN + i.bridge() + ".latest", r.version());
            s.set(KNOWN + i.bridge() + ".url", r.url());
        }
        if (answered) look.stamp();
    }

    /** {@code repo}'s latest release, or null when the call failed or the answer wasn't one (one line in the log). */
    private @Nullable Release ask(String repo) {
        try {
            Release r = BridgePolicy.parse(fetcher.fetch(repo), repo);
            if (r == null) System.err.println("Bridge release check: no release in " + repo + "'s answer");
            return r;
        } catch (Exception e) { // NOPMD: AvoidCatchingGenericException, any failure of the call is the same: nothing heard
            System.err.println("Bridge release check of " + repo + " failed: " + e.getMessage());
            return null;
        }
    }

    /** What's told, worked out again from what's installed now and what was heard; listeners hear a change. */
    private void refresh() {
        Settings s = Settings.get();
        List<Outdated> now = s.checkUpdates() ? BridgePolicy.outdated(installed.get(), b -> known(s, b)) : List.of();
        if (now.equals(shown)) return;
        shown = now;
        listeners.forEach(Runnable::run);
    }

    private static @Nullable Release known(Settings s, String bridge) {
        String tag = s.getString(KNOWN + bridge + ".latest");
        String url = s.getString(KNOWN + bridge + ".url");
        return tag == null || url == null ? null : new Release(tag, url);
    }
}
