package app.unichat.service;

import app.unichat.api.Bars.TaskAction;
import app.unichat.api.Bars.TaskLine;
import app.unichat.api.Protection;
import app.unichat.model.Chat;
import app.unichat.model.MimeTypes;
import app.unichat.model.Network;
import app.unichat.service.ArchiveWaking.Step;
import app.unichat.service.ArchiveWaking.Waking;
import app.unichat.service.OlderChats.Answer;
import app.unichat.service.OlderChats.Loading;
import app.unichat.support.I18n;
import app.unichat.support.PathParts;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * What each task bar says, worded once for every window ({@link TaskLine}): files going up, a chat's past explored,
 * what rested waking, a picture protected, older chats loading. Pure: from the state of each piece of work and the time.
 */
public final class TaskLines {
    /** The lines' ids, in the bars' order. */
    public static final String UPLOADS = "uploads";
    public static final String EXPLORING = "exploring";
    public static final String WAKING = "waking";
    public static final String PROTECTION = "protection";
    public static final String OLDER_CHATS = "olderChats";
    /** The actions' ids. */
    static final String CANCEL = "cancel";
    static final String CLOSE = "close";
    static final String STOP = "stop";
    /** Stopping a chat's past names that chat: a line moved on to another one stops nothing a window drew. */
    static final String STOP_PREFIX = STOP + ":";
    /** A bar's progress with no count: it moves without saying how far. */
    public static final double UNKNOWN = -1;

    private TaskLines() {}

    /** The batch of files going up: null when there's none (idle). */
    public static @Nullable TaskLine uploads(UploadQueue.Status s, @Nullable Chat chat, String kind, long now) {
        if (s.idle()) return null;
        String count = percent(s.overall());
        if (s.finished()) {
            String text = I18n.t("uploadBar.done", s.sent(), s.total());
            if (s.failed() > 0) text += " · " + I18n.n("uploadBar.failed", s.failed());
            String refused = s.refused();
            String why = refused == null ? "" : refused; // why a file couldn't go as asked: it wasn't tried again
            return new TaskLine(UPLOADS, s.failed() > 0 ? "failed" : "done", null, text, why, "", "", null, "", count, "",
                    s.overall(), why.isEmpty() ? text : text + ". " + why, List.of(action(CLOSE, I18n.t("uploadBar.close"))));
        }
        UploadQueue.Upload u = Objects.requireNonNull(s.current(), "a batch neither idle nor finished has a file going");
        StringBuilder text = new StringBuilder(I18n.t("uploadBar.sending", s.position(), s.total()));
        if (s.sent() > 0) text.append(" · ").append(I18n.n("uploadBar.sentSoFar", s.sent()));
        if (s.failed() > 0) text.append(" · ").append(I18n.n("uploadBar.failed", s.failed()));
        String title = chat == null || chat.title() == null ? "" : chat.title();
        String stage = stage(s, chat == null ? "" : chat.network().displayName(), now);
        String eta = eta(s.etaMs());
        String a11y = I18n.t("uploadBar.a11y", s.position(), s.total(), title, (int) Math.floor(s.overall() * 100)) + ". " + stage
                + (s.etaMs() >= 0 ? ". " + eta : "");
        return new TaskLine(UPLOADS, kind, "image".equals(kind) ? u.file() : null, text.toString(), PathParts.name(u.file()),
                I18n.t("uploadBar.where", title), I18n.t("uploadBar.goToChat", title), u.chatId(), stage, count, eta, s.overall(), a11y,
                List.of(action(CANCEL, I18n.t("uploadBar.cancel"))));
    }

    /** What happens to the current file now, as the bar's second line says it. */
    static String stage(UploadQueue.Status s, String network, long now) {
        String attempt = s.retries() > 0 ? " · " + I18n.t("uploadBar.attempt", s.retries() + 1) : "";
        return switch (s.phase()) {
            case UPLOADING -> I18n.t("uploadBar.stage.uploading", (int) Math.floor(s.progress() * 100)) + attempt;
            case DELIVERING -> I18n.t("uploadBar.stage.delivering", network.isEmpty() ? I18n.t("uploadBar.theNetwork") : network) + attempt;
            case RETRYING -> I18n.n("uploadBar.retrying", s.retries()) + " · "
                    + I18n.t("uploadBar.stage.retryIn", Math.max(0, (s.retryAt() - now + 999) / 1000));
        };
    }

    /** What a button's id does: a chat's stop is {@link #STOP} whatever its chat. */
    static String does(String itemId) {
        return itemId.startsWith(STOP_PREFIX) ? STOP : itemId;
    }

    /** "image", "video" or "file", by what the system says it is, else by its name: {@code uploads}' {@code kind}. */
    static String kind(Path f) {
        String mime = MimeTypes.of(f);
        return mime.startsWith("image/") ? "image" : mime.startsWith("video/") ? "video" : "file";
    }

    /**
     * A chat's past explored: {@code id} of the chats {@code running}, its {@code chat} and where it is; null when none
     * runs.
     */
    public static @Nullable TaskLine exploring(List<String> running, String id, @Nullable Chat chat, Saving.Exploring e, ZoneId zone) {
        if (running.isEmpty()) return null;
        String title = chat == null || chat.title() == null ? "" : chat.title();
        String where = chat == null ? "" : title + (running.size() > 1 ? " " + I18n.t("exploreBar.more", running.size() - 1) : "");
        String stage = pastState(e, zone).replace("\n", " · ");
        Saving.Now doing = e.now();
        double done = doing != null && doing.doing() == Saving.Doing.DOWNLOADING && doing.done() >= 0 ? doing.done() : UNKNOWN;
        boolean halting = doing != null && doing.doing() == Saving.Doing.STOPPING;
        String what = I18n.t("exploreBar.title");
        TaskAction stop = new TaskAction(STOP_PREFIX + id, I18n.t(halting ? "chatOptions.pastStopping" : "chatOptions.pastStop"),
                I18n.t("exploreBar.stop", title), !halting);
        return new TaskLine(EXPLORING, "download", null, what, "", where, where, id, stage, "", "", done,
                String.join(" ", what, where, stage).strip(), List.of(stop));
    }

    /** Where exploring a chat's past is, as its options and the bar say it (two lines: what it does, then its counts). */
    public static String pastState(Saving.Exploring e, ZoneId zone) {
        String counts = e.looked() + e.saved() + e.unavailable() == 0 ? ""
                : I18n.t("chatOptions.pastCounts", e.looked(), e.saved(), e.unavailable());
        String doing;
        if (e.running()) {
            Saving.Now now = e.now();
            Instant at = now == null ? null : now.at();
            doing = now == null ? I18n.t("chatOptions.pastRunning") : switch (now.doing()) {
                case LOOKING -> I18n.t("chatOptions.pastLooking", day(Objects.requireNonNull(at, MESSAGE_TIME), zone));
                case DOWNLOADING -> I18n.t("chatOptions.pastDownloading", now.what(), day(Objects.requireNonNull(at, MESSAGE_TIME), zone))
                        + (now.done() < 0 ? "" : " · " + Math.round(now.done() * 100) + " %");
                case ASKING_OLDER -> at == null ? I18n.t("chatOptions.pastRunning") : I18n.t("chatOptions.pastAsking", day(at, zone));
                case STOPPING -> I18n.t("chatOptions.pastStopping");
            };
        } else if (e.start()) {
            doing = I18n.t("chatOptions.pastAtStart");
        } else {
            Instant back = e.back();
            doing = back == null ? "" : I18n.t("chatOptions.pastUntil", day(back, zone));
        }
        return counts.isEmpty() ? doing : doing.isEmpty() ? counts : doing + "\n" + counts;
    }

    /** Why looking and downloading have a time: PastExplorer always gives the message's. */
    private static final String MESSAGE_TIME = "looking and downloading always say the message's time";

    /** {@code at}'s day where the core's clock is ({@code zone}), never the computer's own: one rule for every window. */
    private static String day(Instant at, ZoneId zone) {
        return java.time.format.DateTimeFormatter.ofPattern("d MMM yyyy", I18n.locale()).format(at.atZone(zone));
    }

    /** What rested waking ({@code w}), or that all is up to date after it ({@code upToDate}). */
    public static TaskLine waking(Waking w, boolean upToDate) {
        boolean server = !upToDate && w.step() == Step.SERVER;
        boolean counts = !upToDate && !server;
        String what = upToDate ? I18n.t("restBar.done") : server ? I18n.t("restBar.server", w.server())
                : I18n.t(w.step() == Step.RETRYING ? "restBar.retrying" : "restBar.waking");
        String stage = counts ? I18n.t("restBar.chats") : "";
        String count = counts ? I18n.t("restBar.count", w.done(), w.total()) : "";
        double done = upToDate ? 1 : server ? UNKNOWN : w.fraction();
        return new TaskLine(WAKING, "archive", null, what, "", "", "", null, stage, count, "", done,
                String.join(" ", what, stage, count).strip(), List.of());
    }

    /** A picture being protected, or that failed; null when nothing is (idle, done, cancelled). */
    public static @Nullable TaskLine protection(Protection s, long now) {
        if (s.phase() == Protection.Phase.IDLE || s.phase() == Protection.Phase.DONE || s.phase() == Protection.Phase.CANCELLED) return null;
        String level = I18n.t("cloak.level." + Objects.requireNonNull(s.level(), "a job under way or failed has its level").name());
        boolean failed = s.phase() == Protection.Phase.FAILED;
        String what = I18n.t(failed ? "cloak.bar.failed" : "cloak.bar.protecting", s.file(), level);
        String error = s.error();
        String stage = failed ? (error == null ? "" : error)
                : s.phase() == Protection.Phase.INSTALLING ? I18n.t(Objects.requireNonNull(s.stepKey(), "installing says its step"))
                : I18n.t("cloak.bar.working");
        String count = s.fraction() >= 0 && !failed ? percent(s.fraction()) : "";
        String eta = failed || s.phase() != Protection.Phase.PROTECTING ? "" : eta(etaMs(s, now));
        Double done = failed ? null : s.fraction() < 0 ? UNKNOWN : s.fraction();
        String a11y = what + ". " + stage + (count.isEmpty() ? "" : ", " + count) + (eta.isEmpty() ? "" : ". " + eta);
        TaskAction act = failed ? action(CLOSE, I18n.t("cloak.bar.close")) : action(CANCEL, I18n.t("cloak.bar.cancel"));
        return new TaskLine(PROTECTION, "shield", null, what, "", "", "", null, stage, count, eta, done, a11y, List.of(act));
    }

    /** From the pace so far; unknown (-1) until a little has been done. */
    static long etaMs(Protection s, long now) {
        if (s.fraction() < 0.02 || s.startedMs() <= 0) return -1;
        long spent = now - s.startedMs();
        return (long) (spent * (1 - s.fraction()) / s.fraction());
    }

    /** "Load older chats" running ({@code l}), or its answers once {@code done}. */
    public static TaskLine olderChats(Loading l, boolean done) {
        if (done) {
            String what = result(l.answers());
            return new TaskLine(OLDER_CHATS, "chat", null, what, "", "", "", null, "", "", "", 1.0, what, List.of());
        }
        String what = I18n.t("olderChats.bar.loading", l.network().displayName());
        String stage = switch (l.stage()) {
            case RESTARTING -> I18n.t("olderChats.bar.restarting");
            case ASKING -> I18n.t("olderChats.bar.asking");
            case ARRIVING, DONE -> I18n.n("olderChats.bar.arriving", l.newChats());
        };
        String count = I18n.t("olderChats.bar.count", Math.min(l.done() + 1, l.total()), l.total());
        String networks = I18n.t("olderChats.bar.networks");
        double fraction = l.total() == 0 ? UNKNOWN : (double) l.done() / l.total();
        return new TaskLine(OLDER_CHATS, "chat", null, what, "", "", "", null, stage, count, networks, fraction,
                String.join(" ", what, stage, count, networks).strip(), List.of());
    }

    /** "37 new chats: Telegram 30, Discord 7. WhatsApp: nothing more. Instagram: not possible, …" */
    static String result(Map<Network, Answer> answers) {
        List<String> loaded = new ArrayList<>();
        List<String> rest = new ArrayList<>();
        int total = 0;
        for (Map.Entry<Network, Answer> e : answers.entrySet()) {
            String name = e.getKey().displayName();
            switch (e.getValue()) {
                case Answer.Loaded(int chats) -> {
                    total += chats;
                    loaded.add(I18n.t("olderChats.bar.loadedFrom", name, chats));
                }
                case Answer.NothingMore() -> rest.add(I18n.t("olderChats.bar.nothingMore", name));
                case Answer.NotPossible(String reason) -> rest.add(I18n.t("olderChats.bar.notPossible", name, reason));
            }
        }
        List<String> out = new ArrayList<>();
        out.add(loaded.isEmpty() ? I18n.t("olderChats.bar.noneNew") : I18n.n("olderChats.bar.loaded", total, String.join(", ", loaded)));
        out.addAll(rest);
        return String.join(" ", out);
    }

    /** "37 %": whole numbers, and 100 only when everything is done (99.6 % reads 99 %). */
    static String percent(double fraction) {
        return (int) Math.floor(Math.max(0, Math.min(1, fraction)) * 100) + " %";
    }

    /** "faltan ~1 h 20 min", "faltan ~12 min", "falta menos de un minuto"; "" when unknown. */
    static String eta(long ms) {
        if (ms < 0) return "";
        long min = Math.round(ms / 60_000.0);
        if (min < 1) return I18n.t("uploadBar.etaSoon");
        return min < 60 ? I18n.t("uploadBar.etaMinutes", min) : I18n.t("uploadBar.etaHours", min / 60, min % 60);
    }

    private static TaskAction action(String id, String label) {
        return new TaskAction(id, label, label, true);
    }
}
