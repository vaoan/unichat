package app.unichat.service;

import app.unichat.api.Bars.TaskAction;
import app.unichat.api.Bars.TaskLine;
import app.unichat.api.ImageProtection;
import app.unichat.api.Protection;
import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.service.OlderChats.Loading;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * The task bars of a session, the same for every window ({@link TaskLine}): it listens to each piece of work while a
 * window listens to its bars, counts a retry down each second, keeps "up to date" and older chats' answers for their
 * time, takes a batch that went fine off after a moment, and tells the windows at most every {@link #COALESCE_MS}.
 */
final class Tasks {
    /** "Up to date" after waking, for this long. */
    static final long UP_TO_DATE_MS = 4000;
    /** Older chats' answers, for this long. */
    static final long RESULT_MS = 6000;
    /** A batch that went fine says so for this long, then goes; one with failures waits to be closed. */
    static final long DONE_SHOWN_MS = 5000;
    /** A retry's countdown moves each second. */
    static final long TICK_MS = 1000;
    /** Progress comes many times a second: the windows hear of it at most this often. */
    static final long COALESCE_MS = 100;

    /** Where each piece of work is, read when the windows start listening (a test's roles are put back meanwhile). */
    record Sources(Supplier<UploadQueue> uploads, Supplier<Saving> saving, ArchiveWaking waking,
                   Supplier<ImageProtection> protection, Supplier<@Nullable OlderChats> older, ChatReader chats) {}

    /** The pieces followed while the windows listen. */
    private record Followed(UploadQueue uploads, Saving saving, ImageProtection protection, @Nullable OlderChats older) {}

    private final Sources sources;
    private final Later later;
    private final Clock clock;
    private final Runnable tell;
    @SuppressWarnings("UnnecessaryLambda") // one instance: each remove takes away what its add added
    private final Runnable onChange = this::changed;

    // All guarded by this.
    private @Nullable Followed followed;
    /** Waking was seen going, so its end is worth saying. */
    private boolean sawWaking;
    /** The end of waking being said, until its moment has passed. */
    private @Nullable Waking upToDate;
    /** The last older chats' end said (or the one there when the windows started listening): never said again. */
    private @Nullable Loading said;
    /** The older chats' answers being said, until their moment has passed. */
    private @Nullable Loading answers;
    /** The chat whose past the line shows, kept while it's still explored. */
    private @Nullable String exploringShown;
    private @Nullable Runnable hideUploads;
    private @Nullable Runnable ticking;
    private @Nullable Runnable telling;

    Tasks(Sources sources, Later later, Clock clock, Runnable tell) {
        this.sources = sources;
        this.later = later;
        this.clock = clock;
        this.tell = tell;
    }

    /** The windows listen from now: each piece of work is heard. */
    void follow() {
        Followed f;
        synchronized (this) {
            if (followed != null) return;
            OlderChats older = sources.older().get();
            f = new Followed(sources.uploads().get(), sources.saving().get(), sources.protection().get(), older);
            followed = f;
            Waking w = sources.waking().waking();
            sawWaking = w != null && w.step() != Step.DONE;
            Loading before = older == null ? null : older.loading();
            said = running(before) ? null : before; // an end from before the windows listened isn't said
        }
        f.uploads().addListener(onChange);
        f.saving().addExploringListener(onChange);
        sources.waking().addWakingListener(onChange);
        f.protection().addListener(onChange);
        OlderChats older = f.older();
        if (older != null) older.addLoadingListener(onChange);
        changed();
    }

    /** No window listens: nothing is heard, and no timer runs. */
    void unfollow() {
        Followed f;
        synchronized (this) {
            f = followed;
            if (f == null) return;
            followed = null;
            for (Runnable r : new Runnable[] {hideUploads, ticking, telling}) if (r != null) r.run();
            hideUploads = null;
            ticking = null;
            telling = null;
            upToDate = null;
            answers = null;
        }
        f.uploads().removeListener(onChange);
        f.saving().removeExploringListener(onChange);
        sources.waking().removeWakingListener(onChange);
        f.protection().removeListener(onChange);
        OlderChats older = f.older();
        if (older != null) older.removeLoadingListener(onChange);
    }

    private static boolean running(@Nullable Loading l) {
        return l != null && l.stage() != OlderChats.Stage.DONE;
    }

    /**
     * A piece of work changed: what's said for a while starts its time, a timer starts or stops; the windows hear it
     * soon. What each piece says is read before the lock: a piece may tell while it holds its own.
     */
    private void changed() {
        Followed f;
        synchronized (this) {
            f = followed;
        }
        if (f == null) return;
        Waking w = sources.waking().waking();
        OlderChats older = f.older();
        Loading l = older == null ? null : older.loading();
        UploadQueue.Status s = f.uploads().status();
        Protection.Phase p = f.protection().status().phase();
        synchronized (this) {
            if (followed != f) return;
            waking(w);
            older(l);
            uploads(s, f.uploads());
            tellSoon();
        }
        if (p == Protection.Phase.DONE || p == Protection.Phase.CANCELLED) f.protection().dismiss(); // the upload bar shows it going on
    }

    private void waking(@Nullable Waking w) {
        if (w != null && w.step() != Step.DONE) sawWaking = true;
        if (w == null || w.step() != Step.DONE || !sawWaking) return;
        sawWaking = false;
        upToDate = w;
        var _ = later.after(UP_TO_DATE_MS, () -> upToDateOver(w));
    }

    private void older(@Nullable Loading l) {
        if (l == null || running(l) || l == said) return;
        said = l;
        answers = l;
        var _ = later.after(RESULT_MS, () -> answersOver(l));
    }

    private void uploads(UploadQueue.Status s, UploadQueue q) {
        boolean wentFine = s.finished() && s.failed() == 0;
        if (wentFine && hideUploads == null) {
            hideUploads = later.after(DONE_SHOWN_MS, q::dismiss);
        } else if (!wentFine && hideUploads != null) {
            hideUploads.run();
            hideUploads = null;
        }
        boolean counting = !s.idle() && !s.finished() && s.phase() == UploadQueue.Phase.RETRYING;
        if (counting && ticking == null) ticking = later.after(TICK_MS, () -> {
            synchronized (this) {
                ticking = null;
            }
            changed();
        });
        else if (!counting && ticking != null) {
            ticking.run();
            ticking = null;
        }
    }

    /** The archive's "up to date" for {@code w} has been said long enough: it goes, and the windows hear it. */
    private synchronized void upToDateOver(Waking w) {
        if (followed == null) return;
        if (upToDate == w) upToDate = null;
        tellSoon();
    }

    /** The older chats' answers of {@code l} have been said long enough: they go, and the windows hear it. */
    private synchronized void answersOver(Loading l) {
        if (followed == null) return;
        if (answers == l) answers = null;
        tellSoon();
    }

    private void tellSoon() {
        if (telling != null) return;
        telling = later.after(COALESCE_MS, () -> {
            synchronized (this) {
                telling = null;
            }
            tell.run();
        });
    }

    /** What each piece of work says now, read outside the lock. */
    private record Now(UploadQueue.Status uploads, Saving saving, List<String> running, @Nullable Waking waking, Protection protection,
                       @Nullable Loading loading, long at) {}

    private Now now() {
        Followed f;
        synchronized (this) {
            f = followed;
        }
        UploadQueue queue = f != null ? f.uploads() : sources.uploads().get();
        Saving saving = f != null ? f.saving() : sources.saving().get();
        ImageProtection protection = f != null ? f.protection() : sources.protection().get();
        OlderChats older = f != null ? f.older() : sources.older().get();
        return new Now(queue.status(), saving, saving.exploringChats(), sources.waking().waking(), protection.status(),
                older == null ? null : older.loading(), clock.millis());
    }

    /** The chat the exploring line shows: the one it showed while that one runs, else the first running (sticky). */
    private synchronized @Nullable String exploringShown(List<String> running) {
        String was = exploringShown;
        String id = was != null && running.contains(was) ? was : running.isEmpty() ? null : running.getFirst();
        exploringShown = id;
        return id;
    }

    /** The lines shown now, in the bars' order. What each piece says is read before the lock, as in {@link #changed}. */
    List<TaskLine> lines() {
        Now n = now();
        String id = exploringShown(n.running());
        Waking w = n.waking();
        Loading l = n.loading();
        boolean wakingSaid;
        boolean answersSaid;
        synchronized (this) {
            wakingSaid = w != null && w == upToDate;
            answersSaid = l != null && l == answers;
        }
        List<TaskLine> out = new ArrayList<>();
        UploadQueue.Upload u = n.uploads().current();
        add(out, TaskLines.uploads(n.uploads(), u == null ? null : sources.chats().chat(u.chatId()), n.at()));
        if (id != null) add(out, TaskLines.exploring(n.running(), id, sources.chats().chat(id), n.saving().exploring(id)));
        if (w != null && (w.step() != Step.DONE || wakingSaid)) out.add(TaskLines.waking(w, wakingSaid));
        add(out, TaskLines.protection(n.protection(), n.at()));
        if (l != null && (running(l) || answersSaid)) out.add(TaskLines.olderChats(l, answersSaid));
        return out;
    }

    private static void add(List<TaskLine> out, @Nullable TaskLine line) {
        if (line != null) out.add(line);
    }

    /**
     * The person pressed {@code itemId} on the line {@code taskId}: done only when that line offers it now, enabled;
     * otherwise refused with the words to show.
     */
    CompletableFuture<Void> act(String taskId, String itemId) {
        TaskLine line = lines().stream().filter(l -> l.id().equals(taskId)).findFirst().orElse(null);
        TaskAction a = line == null ? null : line.actions().stream().filter(x -> x.id().equals(itemId)).findFirst().orElse(null);
        if (line == null || a == null || !a.enabled()) return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("tasks.gone")));
        switch (taskId + "/" + itemId) {
            case TaskLines.UPLOADS + "/" + TaskLines.CANCEL -> sources.uploads().get().cancel();
            case TaskLines.UPLOADS + "/" + TaskLines.CLOSE -> sources.uploads().get().dismiss();
            case TaskLines.EXPLORING + "/" + TaskLines.STOP -> sources.saving().get().stopExploring(java.util.Objects.requireNonNull(line.chatId(), "an exploring line names its chat"));
            case TaskLines.PROTECTION + "/" + TaskLines.CANCEL -> sources.protection().get().cancel();
            case TaskLines.PROTECTION + "/" + TaskLines.CLOSE -> sources.protection().get().dismiss();
            default -> { return CompletableFuture.failedFuture(new IllegalStateException(I18n.t("tasks.gone"))); }
        }
        return CompletableFuture.completedFuture(null);
    }
}
