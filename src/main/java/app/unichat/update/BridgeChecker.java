package app.unichat.update;

import app.unichat.api.BridgeReleases;
import app.unichat.api.Release;
import app.unichat.settings.Settings;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.LinkedHashSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Asks GitHub, about once a day ({@link DailyLook}, with "Check for updates" on), for the latest release of each
 * repository a bridge can come from (all of them, so GitHub never learns which networks are used here), and says which
 * bridges installed here are behind theirs ({@link BridgePolicy}). Only told, never downloaded nor installed. Each
 * repository is asked once a round (Instagram and Messenger share mautrix/meta); its tag is kept in
 * {@code app.update.repo.<owner/name>} (this machine only), so a restart shows it without asking. A failed or malformed
 * answer changes nothing kept and shows nothing new; a round where no answer was read isn't stamped, so the next hourly
 * look asks again. What's installed is read again at every look, so a bridge brought up to date stops being told.
 */
public final class BridgeChecker implements BridgeReleases {
    static final String LAST_CHECK = "app.update.bridges.lastCheck";
    /** Followed by a repository ({@code mautrix/whatsapp}): the tag of its latest release, as last heard. */
    static final String KNOWN = "app.update.repo.";
    private static final BridgeChecker INSTANCE = new BridgeChecker();

    private final Fetcher fetcher;
    private final DailyLook look;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Supplier<List<Installed>> installed;
    /** Every repository a bridge can come from (versions.env's), asked about alike. */
    private volatile List<String> repos;
    /** What's told now: worked out on the worker, read by every window's rail as often as it's drawn. */
    private volatile List<Outdated> shown = List.of();

    /** What answers GitHub's call for a repository: the body, or an exception. */
    @FunctionalInterface
    interface Fetcher { String fetch(String repo) throws Exception; } // NOPMD: SignatureDeclareThrowsException, a callback: GitHub's call or a test's answer, failing as they do

    private BridgeChecker() { this(System::currentTimeMillis, repo -> GitHubLatest.fetch(GitHubLatest.of(repo)), List::of, List.of()); }

    @SuppressFBWarnings(value = "SING_SINGLETON_HAS_NONPRIVATE_CONSTRUCTOR", justification = "package-private for the tests, which give a clock, a fetcher and the bridges installed")
    BridgeChecker(LongSupplier clock, Fetcher fetcher, Supplier<List<Installed>> installed, List<String> repos) {
        this.fetcher = fetcher;
        this.installed = installed;
        this.repos = List.copyOf(repos);
        this.look = new DailyLook("bridge-check", clock, LAST_CHECK, this::check, this::refresh);
    }

    public static BridgeChecker get() { return INSTANCE; }

    /**
     * Starts the daily look at {@code from}, every repository a bridge can come from, for the bridges {@code here} says
     * are installed (the real app only). Again: nothing more.
     */
    public synchronized void start(Supplier<List<Installed>> here, List<String> from) {
        if (look.started()) return;
        installed = here;
        repos = List.copyOf(from);
        look.start();
    }

    /** Begun as {@link #start} does, but with no hourly looks (a test ticks by hand): its listener of being seen. */
    synchronized @Nullable Consumer<Boolean> begin() { return look.begin(); }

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

    /**
     * One round, on the worker: every repository Unichat can install from is asked, the same for everyone, so what GitHub
     * hears never says which networks this person uses; none while no bridge is installed here.
     */
    private void check() {
        if (installed.get().isEmpty()) return;
        Settings s = Settings.get();
        boolean answered = false;
        for (String repo : new LinkedHashSet<>(repos)) {
            if (!BridgePolicy.repo(repo)) continue;
            Release r = ask(repo);
            if (r == null) continue;
            answered = true;
            s.set(KNOWN + repo, r.version());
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
        List<Outdated> now = s.checkUpdates() ? BridgePolicy.outdated(installed.get(), i -> known(s, i.repo())) : List.of();
        if (now.equals(shown)) return;
        shown = now;
        listeners.forEach(Runnable::run);
    }

    private static @Nullable Release known(Settings s, String repo) {
        String tag = s.getString(KNOWN + repo);
        return tag == null || !BridgePolicy.repo(repo) ? null : BridgePolicy.release(repo, tag);
    }
}
