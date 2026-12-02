package app.unichat.ui.timeline;

import app.unichat.autosave.KeptLine;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.support.I18n;
import app.unichat.ui.FxCoalescer;
import javafx.scene.Node;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

/**
 * Older texts the person's computers kept ({@code autosave/AutoSave.olderThan}), shown above the open chat once it has
 * no older history to load here: asked off the FX thread when that happens or its oldest message changes, drawn again
 * through a coalescer when they come. Rows of their own ({@link ThreadRows.KeptRow}), drawn by {@link KeptRowView} as
 * plain text, so nothing built on messages (menus, replies, forwarding, capture, reactions, unread) ever sees them.
 */
public final class KeptTexts {
    /** Where the kept texts come from: what was said in {@code chat} before {@code before}, oldest first. */
    @FunctionalInterface
    public interface Source {
        CompletableFuture<List<KeptLine>> olderThan(Chat chat, Instant before);
    }

    /**
     * Snapshot diagnostics: three texts another computer kept, weeks before the chat's first message, two of the chat's
     * and one of mine.
     */
    public static Source demo() {
        return (chat, before) -> {
            Instant at = (before.equals(Instant.MAX) ? Instant.now() : before).minus(java.time.Duration.ofDays(40));
            List<KeptLine> said = new java.util.ArrayList<>();
            for (int i = 1; i <= 3; i++) {
                Instant t = at.plusSeconds(90L * i);
                boolean mine = i == 3;
                said.add(new KeptLine(new app.unichat.autosave.SavedText("$demo" + i, chat.id(), t, t, mine ? "" : chat.title(),
                        mine ? "@me" : "@them", mine, I18n.t("demo.kept." + i), false), "demo"));
            }
            return CompletableFuture.completedFuture(said);
        };
    }

    /** Where nothing is kept: no cloud in the session. */
    public static Source none() {
        return (chat, before) -> CompletableFuture.completedFuture(List.of());
    }

    /** What was asked last: of which chat, from before when. */
    private record Asked(String chatId, Instant before) {}

    /** An answer, with the question it answers. */
    private record Answer(Asked asked, List<KeptLine> lines) {}

    private final Runnable rebuild;
    private final FxCoalescer arrived = new FxCoalescer(this::arrive);
    private final FxCoalescer anew = new FxCoalescer(this::askAgain);
    private Source source = none();
    private Function<String, @Nullable String> names = machine -> null;
    /** FX thread. */
    private @Nullable Asked asked;
    /** What came for the open chat. FX thread. */
    private List<KeptLine> lines = List.of();
    private volatile @Nullable Answer answer;
    /** A question whose read failed: asked again at the next redraw. */
    private volatile @Nullable Asked failed;

    /** @param rebuild builds the open chat's rows again (FX thread) */
    KeptTexts(Runnable rebuild) {
        this.rebuild = rebuild;
    }

    /**
     * Where the texts come from, and each other computer's name by its machine (null: not known): the root's, with the
     * person's vault. Asked again now. FX thread.
     */
    public void use(Source from, Function<String, @Nullable String> computers) {
        source = from;
        names = computers;
        asked = null;
        lines = List.of();
        rebuild.run();
    }

    /**
     * The open chat's rows: its messages, under what was kept from before its oldest one when {@code hasOlder} is false.
     * Asks for them when that's new. FX thread.
     */
    List<ThreadRows.Row> rows(Chat chat, List<Message> messages, boolean hasOlder) {
        ZoneId zone = ZoneId.systemDefault();
        if (hasOlder) return ThreadRows.build(messages, List.of(), true, zone);
        Instant before = messages.isEmpty() ? Instant.MAX : messages.getFirst().timestamp();
        Asked now = new Asked(chat.id(), before);
        if (!now.equals(asked)) {
            Asked was = asked;
            if (was == null || !was.chatId().equals(chat.id())) lines = List.of(); // another chat's never show here
            asked = now;
            var _ = source.olderThan(chat, before).whenComplete((found, e) -> {
                if (e != null) {
                    System.err.println("Kept texts not read: " + e.getClass().getSimpleName());
                    failed = now;
                    arrived.request();
                    return;
                }
                answer = new Answer(now, found);
                arrived.request();
            });
        }
        return ThreadRows.build(messages, lines.stream().filter(l -> l.text().at().isBefore(before)).toList(), false, zone);
    }

    /** Other computers' texts came from the cloud: the open chat's asked again. Any thread. */
    public void textsArrived() {
        anew.request();
    }

    private void askAgain() {
        asked = null;
        rebuild.run();
    }

    /** An answer came: shown if it's for what's asked now; a failed read is asked again at the next redraw. */
    private void arrive() {
        Asked f = failed;
        failed = null;
        if (f != null && f.equals(asked)) asked = null;
        Answer a = answer;
        answer = null;
        if (a == null || !a.asked().equals(asked)) return;
        lines = named(a.lines());
        rebuild.run();
    }

    /**
     * The vault's names may have changed (it locked, a computer went): the lines no name vouches for any more go now, not
     * when the chat next asks, and the chat asks again. FX thread.
     */
    public void namesChanged() {
        List<KeptLine> still = named(lines);
        if (still.size() == lines.size()) return;
        lines = still;
        asked = null;
        rebuild.run();
    }

    /** Anyone who can write the texts folder can plant one there: only this computer's and those the vault names show. */
    private List<KeptLine> named(List<KeptLine> all) {
        return all.stream().filter(l -> l.machine() == null || names.apply(l.machine()) != null).toList();
    }

    /** A kept row or its header drawn, {@code width} the list's; null for any other row. */
    @Nullable Node node(ThreadRows.Row row, double width) {
        if (row instanceof ThreadRows.KeptHeaderRow h) return KeptRowView.header(title(h));
        if (row instanceof ThreadRows.KeptRow k) return KeptRowView.row(k, MessageRowView.bubbleWidth(width));
        return null;
    }

    /** What a screen reader says for a kept row or its header; null for any other row. */
    @Nullable String describe(ThreadRows.Row row) {
        if (row instanceof ThreadRows.KeptHeaderRow h) return title(h) + ", " + I18n.n("kept.count", h.count()) + ". " + I18n.t("kept.hint");
        if (row instanceof ThreadRows.KeptRow k) {
            var t = k.line().text();
            return I18n.t("kept.row", computer(k.line().machine()), KeptRowView.sender(t), KeptRowView.when(t.at()), KeptRowView.text(t));
        }
        return null;
    }

    private String title(ThreadRows.KeptHeaderRow h) {
        String machine = h.computer();
        return machine == null ? I18n.t("kept.title") : I18n.t("kept.titleFrom", computer(machine));
    }

    /** The computer a text was kept on, by name: this one, or the vault's name for it (only those are shown). */
    private String computer(@Nullable String machine) {
        if (machine == null) return I18n.t("kept.here");
        return java.util.Objects.requireNonNullElse(names.apply(machine), "");
    }
}
