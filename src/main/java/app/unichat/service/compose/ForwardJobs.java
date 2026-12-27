package app.unichat.service.compose;

import app.unichat.api.Forwards;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.service.Forwarding;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The session's forward going on, as every window's bar draws it: one at a time (a GIF made from a video takes
 * seconds), followed until closed; one where all went goes by itself 5 s after it ends, one where some failed stays
 * until closed. A forward started while another goes takes the bar (the one before goes on, unseen).
 */
final class ForwardJobs {
    /** How long a forward where all went is still shown. */
    static final long DONE_SHOWN_MS = 5_000;

    private final ChatService svc;
    private final Later later;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** The forward followed, and which one it is (a timer of one before doesn't close the next). Guarded by this. */
    private Forwarding.@Nullable Job job;
    private int shown;
    @SuppressWarnings("UnnecessaryLambda") // one instance: removeListener takes away what addListener added
    private final Runnable onJob = this::jobChanged;

    ForwardJobs(ChatService svc, Later later) {
        this.svc = svc;
        this.later = later;
    }

    void addListener(Runnable l) { listeners.add(l); }

    void removeListener(Runnable l) { listeners.remove(l); }

    /** Follows {@code j} from now on. */
    void follow(Forwarding.Job j) {
        Forwarding.Job before;
        synchronized (this) {
            before = job;
            job = j;
            shown++;
        }
        if (before != null) before.removeListener(onJob);
        j.addListener(onJob);
        jobChanged();
    }

    void stop() {
        Forwarding.Job j;
        synchronized (this) {
            j = job;
        }
        if (j != null) j.cancel();
    }

    void close() {
        Forwarding.Job j;
        synchronized (this) {
            j = job;
            job = null;
            shown++;
        }
        if (j != null) j.removeListener(onJob);
        tell();
    }

    /** The session ended: nothing more is followed. */
    void end() {
        close();
        listeners.clear();
    }

    private void jobChanged() {
        Forwarding.Job j;
        int which;
        synchronized (this) {
            j = job;
            which = shown;
        }
        if (j != null && j.finished() && j.failed() == 0) {
            later.after(DONE_SHOWN_MS, () -> {
                synchronized (this) {
                    if (shown != which) return; // another took the bar meanwhile, or it was closed
                }
                close();
            });
        }
        tell();
    }

    private void tell() {
        for (Runnable l : listeners) l.run();
    }

    /** The bar as it is now. */
    Forwards.Going going() {
        Forwarding.Job j;
        synchronized (this) {
            j = job;
        }
        if (j == null) return Forwards.Going.NONE;
        int went = j.sent() + j.failed();
        double progress = j.total() == 0 ? 1 : went / (double) j.total();
        String count = I18n.t("forwardBar.count", went, j.total());
        String to = j.currentChat() != null ? j.currentChat() : j.chatIds().getFirst();
        String what;
        String detail;
        String where = "";
        String icon = "forward";
        if (!j.finished()) {
            what = I18n.t(j.cancelled() ? "forwardBar.stopping" : "forwardBar.going", where(j));
            Message going = j.current();
            detail = going == null ? "" : shown(going);
            Chat c = svc.chat(to);
            where = I18n.t("uploadBar.where", c == null ? "" : c.title());
        } else {
            what = j.failed() > 0 ? I18n.n("forwardBar.failed", j.failed(), j.sent())
                    : I18n.t(j.cancelled() ? "forwardBar.stopped" : "forwardBar.done", j.sent(), where(j));
            String why = j.refused();
            detail = j.failed() > 0 && why != null ? why : ""; // a GIF no MP4 could be made of says so
            icon = j.failed() > 0 ? "error" : "check";
        }
        String a11y = what + ". " + count + (detail.isEmpty() ? "" : ". " + detail);
        return new Forwards.Going(true, progress, count, what, detail, to, where, !j.finished(), icon, a11y);
    }

    /** "Buga", or "Buga and 2 more". */
    private String where(Forwarding.Job j) {
        Chat first = svc.chat(j.chatIds().getFirst());
        String name = first == null ? "" : ForwardNote.shown(first.title());
        int more = j.chatIds().size() - 1;
        return more == 0 ? name : I18n.n("forwardBar.andMore", more, name);
    }

    /** The message going, in a few words: its file's name, or the start of its text. */
    static String shown(Message m) {
        String name = m.fileName();
        return app.unichat.support.Lines.cut(m.isMedia() && name != null ? name : m.body().strip().replaceAll("\\s+", " "), 60);
    }
}
