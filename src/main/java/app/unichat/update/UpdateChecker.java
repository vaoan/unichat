package app.unichat.update;

import app.unichat.api.AppUpdates;
import app.unichat.api.Release;
import app.unichat.api.UpdateCheck;

import app.unichat.settings.Settings;
import app.unichat.support.AppVersion;
import edu.umd.cs.findbugs.annotations.SuppressFBWarnings;

import java.net.URI;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.LongSupplier;
import org.jspecify.annotations.Nullable;

/**
 * Asks GitHub for Unichat's latest release (Ajustes → Privacidad, {@code app.checkUpdates}): a little after start, then
 * at most once a day, on its own daemon thread. Only GitHub's public API is contacted, with nothing about the person.
 * The answer is kept in settings, so a restart shows a known new version without asking again. Any failure (no
 * network, 404 while the repository is private, rate limit) is one line in the log and nothing on screen. When it asks:
 * {@link DailyLook}.
 */
public final class UpdateChecker implements AppUpdates {
    static final String LAST_CHECK = "app.update.lastCheck";
    static final String LATEST = "app.update.latest";
    static final String LATEST_URL = "app.update.url";
    /** The version the person said "not now" to: theirs, carried sealed to their other computers ({@code app.CloudKept}). */
    public static final String DISMISSED = "app.update.dismissed";
    private static final URI API = GitHubLatest.of("vaoan/unichat");
    private static final UpdateChecker INSTANCE = new UpdateChecker();

    private final List<Consumer<@Nullable Release>> listeners = new CopyOnWriteArrayList<>();
    private final Fetcher fetcher;
    private final DailyLook look;

    /** What answers GitHub's call: the body, or an exception. */
    @FunctionalInterface
    interface Fetcher { String fetch() throws Exception; } // NOPMD: SignatureDeclareThrowsException, a callback: GitHub's call or a test's answer, failing as they do

    private UpdateChecker() { this(System::currentTimeMillis, () -> GitHubLatest.fetch(API)); }

    @SuppressFBWarnings(value = "SING_SINGLETON_HAS_NONPRIVATE_CONSTRUCTOR", justification = "package-private for the tests, which give a clock and a fetcher")
    UpdateChecker(LongSupplier clock, Fetcher fetcher) {
        this.fetcher = fetcher;
        this.look = new DailyLook("update-check", clock, LAST_CHECK, () -> { var _ = check(); });
    }

    public static UpdateChecker get() { return INSTANCE; }

    /** Starts the daily check (the real app only: snapshots and tests never call it). Calling it again does nothing. */
    public void start() { look.start(); }

    /** Seen again: looks at once whether a check is due (the ticks missed meanwhile count as one). */
    Consumer<Boolean> listenToSeen() { return look.listenToSeen(); }

    /** One tick of the daily look (the scheduled one too), on the worker; the future completes when it's done. */
    CompletableFuture<Void> tick() { return look.tick(); }

    /** Completes when everything queued on the worker so far is done (tests wait on it, never on time). */
    CompletableFuture<Void> idle() { return look.idle(); }

    /** Hears the release to tell the person about, or null when there's none any more; on the worker's thread. */
    @Override
    public void addListener(Consumer<@Nullable Release> l) { listeners.add(l); }

    @Override
    public void removeListener(Consumer<@Nullable Release> l) { listeners.remove(l); }

    /** The newer version last heard of, unless dismissed or checks are off; null otherwise. */
    @Override
    public @Nullable Release pending() {
        Settings s = Settings.get();
        if (!s.checkUpdates()) return null;
        String tag = s.getString(LATEST);
        Release known = tag == null ? null : new Release(tag, s.getString(LATEST_URL, UpdatePolicy.RELEASES));
        return UpdatePolicy.shouldShow(known, AppVersion.current(), s.getString(DISMISSED)) ? known : null;
    }

    /** "Not now" for {@code r}: it isn't offered again, a later version will be. */
    @Override
    public void dismiss(Release r) {
        look.execute(() -> {
            Settings.get().set(DISMISSED, r.version());
            tell();
        });
    }

    /** After the setting changed: hide what's shown when turned off, look now when turned on (if a day has passed). */
    @Override
    public void settingChanged() {
        look.execute(() -> {
            tell();
            if (look.started()) look.checkIfDue();
        });
    }

    /** Ajustes → Acerca de: asks now, whatever the setting and the last time (the person pressed the button). */
    @Override
    public CompletableFuture<UpdateCheck> checkNow() {
        return look.supply(this::check);
    }

    private UpdateCheck check() {
        Settings s = Settings.get();
        look.stamp();
        UpdateCheck r;
        try {
            Release latest = UpdatePolicy.parse(fetcher.fetch());
            if (latest == null) throw new IllegalStateException("no release in the answer");
            s.set(LATEST, latest.version());
            s.set(LATEST_URL, latest.url());
            r = new UpdateCheck(AppVersion.isNewer(latest.version(), AppVersion.current()) ? UpdateCheck.Outcome.NEWER : UpdateCheck.Outcome.UP_TO_DATE, latest);
        } catch (Exception e) { // NOPMD: ExceptionAsFlowControl, one failure path for no release and a failed call
            System.err.println("Update check failed: " + e.getMessage());
            r = new UpdateCheck(UpdateCheck.Outcome.FAILED, null);
        }
        tell();
        return r;
    }

    private void tell() {
        Release p = pending();
        for (Consumer<@Nullable Release> l : listeners) l.accept(p);
    }
}
