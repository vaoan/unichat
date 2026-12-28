package app.unichat.service;

import app.unichat.api.CloudSync;
import app.unichat.api.Computer;
import app.unichat.api.Timeline.KeptHeaderRow;
import app.unichat.api.Timeline.KeptRow;
import app.unichat.api.Timeline.Row;
import app.unichat.model.Chat;
import app.unichat.model.KeptLine;
import app.unichat.model.Message;
import app.unichat.model.SavedText;
import app.unichat.support.Formats;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import org.jspecify.annotations.Nullable;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Older texts the person's computers kept ({@link Saving#olderThan}), shown above a chat once it has no older history to
 * load here, as every window's {@link app.unichat.api.Timeline#rows} gives them: asked when that happens or the chat's
 * oldest message changes, asked again after a read that failed, when other computers' texts arrive and when the vault
 * changes; each window told through its timeline's change callback. Only this computer's lines and those of a computer the
 * open vault names show (anyone who can write the texts folder can plant one there), each text and name cut to a size.
 * Shared by every window of a session; heard only while one listens.
 */
final class KeptTexts implements WindowFollower {
    /** The most of a kept text drawn or read out: a stranger's text can be any length. */
    static final int MAX_TEXT = 4_000;
    /** The most of a sender's name, as a computer's name is ({@code cloud/VaultView.label}). */
    static final int MAX_NAME = 64;
    /** The chats whose kept texts are remembered: a few open in a few windows. */
    private static final int CHATS = 32;

    /** Where the kept texts come from: what was said in {@code chat} before {@code before}, oldest first. */
    @FunctionalInterface
    interface Source {
        CompletableFuture<List<KeptLine>> olderThan(Chat chat, Instant before);
    }

    /**
     * What is known of one chat: asked from before {@code before}, its {@code lines} (those of an earlier question until
     * the answer comes), whether a question is on its way, and whether it's asked again at the next look ({@code again}:
     * a read failed, others arrived, the vault changed).
     */
    private record Known(Instant before, List<KeptLine> lines, boolean asking, boolean again) {}

    private final ChatService svc;
    private final Supplier<@Nullable CloudSync> cloud;
    /** Tells every window that a chat's rows changed. */
    private final Consumer<String> changed;
    private final Map<String, Known> known = app.unichat.support.BoundedMap.byUse(CHATS); // guarded by this
    private final GearFollower<Saving> arrivals;
    private final GearFollower<CloudSync> vault;
    /** Snapshot diagnostics: demo texts from a computer named as the demo's. */
    private volatile boolean demo;

    KeptTexts(ChatService svc, Supplier<@Nullable CloudSync> cloud, Consumer<String> changed) {
        this.svc = svc;
        this.cloud = cloud;
        this.changed = changed;
        this.arrivals = new GearFollower<>(() -> Savings.of(svc), Saving::addArrivalListener, Saving::removeArrivalListener, this::askAgain);
        this.vault = new GearFollower<>(cloud, CloudSync::addListener, CloudSync::removeListener, this::askAgain);
    }

    @Override
    public void listening(String window, boolean on) {
        arrivals.listening(window, on);
        vault.listening(window, on);
    }

    @Override
    public void stop() {
        arrivals.stop();
        vault.stop();
    }

    /** The session, so its cloud and what it saves, changed: what's shown is asked again, the new ones heard. */
    void sessionChanged() {
        vault.sourceChanged();
        arrivals.sourceChanged();
        askAgain();
    }

    /** Snapshot diagnostics: three texts another computer kept, weeks before the chat's first message. */
    void showDemo() {
        demo = true;
        askAgain();
    }

    /**
     * Chat {@code chat}'s kept rows, its header first, when the chat has nothing older to load here ({@code hasOlder}
     * false; else none: loading goes first and what it brings would show twice): only what was said before its oldest
     * message ({@code messages}, oldest first). Asks for them when that's new; the windows are told when they come.
     */
    List<Row> rows(Chat chat, List<Message> messages, boolean hasOlder, ZoneId zone, Instant now) {
        if (hasOlder) return List.of();
        CloudSync c = cloud.get();
        if (c == null && !demo) { // without a cloud nothing is kept elsewhere: asked once one comes
            synchronized (this) {
                known.putIfAbsent(chat.id(), new Known(Instant.MIN, List.of(), false, true));
            }
            return List.of();
        }
        Instant before = messages.isEmpty() ? Instant.MAX : messages.getFirst().timestamp();
        boolean ask;
        synchronized (this) {
            Known k = known.get(chat.id());
            ask = k == null || k.again() || !k.before().equals(before);
            if (ask) known.put(chat.id(), new Known(before, k == null ? List.of() : k.lines(), true, false));
        }
        if (ask) ask(chat, before);
        List<KeptLine> lines;
        synchronized (this) { // an answer at once (read already) shows now
            Known k = known.get(chat.id());
            lines = k == null ? List.of() : k.lines();
        }
        Function<String, @Nullable String> names = names(c);
        List<KeptLine> shown = lines.stream().filter(l -> l.text().at().isBefore(before))
                .filter(l -> l.machine() == null || names.apply(l.machine()) != null).toList();
        return of(shown, names, zone, now);
    }

    private void ask(Chat chat, Instant before) {
        Source from = demo ? KeptTexts::demo : (ch, b) -> Savings.of(svc).olderThan(ch, b);
        CompletableFuture<List<KeptLine>> asked;
        try {
            asked = from.olderThan(chat, before);
        } catch (RuntimeException e) {
            asked = CompletableFuture.failedFuture(e);
        }
        var _ = asked.whenComplete((found, e) -> answered(chat.id(), before, e == null ? found : null));
    }

    /** An answer for chat {@code chatId} from before {@code before} came ({@code found} null: the read failed). */
    private void answered(String chatId, Instant before, @Nullable List<KeptLine> found) {
        synchronized (this) {
            Known k = known.get(chatId);
            if (k == null || !k.before().equals(before) || !k.asking()) return; // another question since
            if (found == null) {
                System.err.println("Kept texts not read");
                known.put(chatId, new Known(before, k.lines(), false, true)); // asked again at the next look
                return;
            }
            known.put(chatId, new Known(before, List.copyOf(found), false, false));
        }
        changed.accept(chatId);
    }

    /** Other computers' texts arrived, or the vault or the session changed: every chat known is asked again. Any thread. */
    private void askAgain() {
        List<String> chats;
        synchronized (this) {
            known.replaceAll((id, k) -> new Known(k.before(), k.lines(), k.asking(), true));
            chats = List.copyOf(known.keySet());
        }
        chats.forEach(changed);
    }

    /** Each other computer's name by its machine, as the open vault names it (null: none names it). */
    private Function<String, @Nullable String> names(@Nullable CloudSync c) {
        if (demo) return machine -> I18n.t("demo.kept.computer");
        List<Computer> all = c == null ? List.of() : c.computers();
        return machine -> all.stream().filter(x -> x.machine().equals(machine)).map(Computer::name).findFirst().orElse(null);
    }

    /** The header and a row for each of {@code lines} (all shown), grouped by sender as messages are. */
    static List<Row> of(List<KeptLine> lines, Function<String, @Nullable String> names, ZoneId zone, Instant now) {
        if (lines.isEmpty()) return List.of();
        String from = lines.getFirst().machine();
        for (KeptLine l : lines) if (!java.util.Objects.equals(from, l.machine())) from = null;
        List<Row> rows = new ArrayList<>();
        String title = from == null ? I18n.t("kept.title") : I18n.t("kept.titleFrom", computer(from, names));
        String hint = I18n.t("kept.hint");
        rows.add(new KeptHeaderRow(lines.size(), title, hint, title + ", " + I18n.n("kept.count", lines.size()) + ". " + hint));
        for (int i = 0; i < lines.size(); i++) {
            KeptLine l = lines.get(i);
            boolean first = i == 0 || !sameGroup(lines.get(i - 1), l, zone);
            boolean last = i + 1 == lines.size() || !sameGroup(l, lines.get(i + 1), zone);
            rows.add(row(l, computer(l.machine(), names), first, last, zone, now));
        }
        return rows;
    }

    private static KeptRow row(KeptLine l, String computer, boolean first, boolean last, ZoneId zone, Instant now) {
        SavedText t = l.text();
        String sender = t.mine() ? I18n.t("common.you") : Lines.cut(Lines.one(t.from()), MAX_NAME);
        String text = Lines.cut(t.text(), MAX_TEXT);
        String day = Formats.daySeparator(t.at(), now, zone);
        String time = Formats.time(t.at(), zone);
        return new KeptRow(t.id(), computer, sender + " · " + day, text, time, t.mine(),
                I18n.t("kept.row", computer, sender, day + " " + time, text), first, last);
    }

    /** The computer a text was kept on, by name: this one, or the vault's name for it (only those are shown). */
    private static String computer(@Nullable String machine, Function<String, @Nullable String> names) {
        if (machine == null) return I18n.t("kept.here");
        return Lines.cut(Lines.one(java.util.Objects.requireNonNullElse(names.apply(machine), "")), MAX_NAME);
    }

    private static boolean sameGroup(KeptLine a, KeptLine b, ZoneId zone) {
        return ThreadRows.near(a.text().fromId(), a.text().at(), b.text().fromId(), b.text().at(), zone);
    }

    /** Snapshot diagnostics: two of the chat's texts and one of mine, kept on the demo's computer 40 days before. */
    private static CompletableFuture<List<KeptLine>> demo(Chat chat, Instant before) {
        Instant at = (before.equals(Instant.MAX) ? Instant.now() : before).minus(java.time.Duration.ofDays(40));
        List<KeptLine> said = new ArrayList<>();
        for (int i = 1; i <= 3; i++) {
            Instant t = at.plusSeconds(90L * i);
            boolean mine = i == 3;
            said.add(new KeptLine(new SavedText("$demo" + i, chat.id(), t, t, mine ? "" : chat.title(),
                    mine ? "@me" : "@them", mine, I18n.t("demo.kept." + i), false), "demo"));
        }
        return CompletableFuture.completedFuture(said);
    }
}
