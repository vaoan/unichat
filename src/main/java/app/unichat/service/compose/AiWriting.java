package app.unichat.service.compose;

import app.unichat.api.AiFailure;
import app.unichat.api.Core;
import app.unichat.api.DraftTracker;
import app.unichat.api.StyleCorrection;
import app.unichat.api.StyleStore;
import app.unichat.api.WindowState;
import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.service.Toasts;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One window's AI around its box: a reply drafted from the chat (⌘I), what's written corrected (⌘O), and how the person
 * writes learned from what they send instead of a draft. Only ever text in the box, never sent by itself. Its rules were
 * the Java window's {@code ComposerAi} and {@code AiReplyButton}'s.
 */
final class AiWriting {
    /** Earlier corrections a draft sees as examples: a few, the chat's own first (a long list costs time and tokens). */
    static final int EXAMPLES = 6;

    /** One button's job: what it's for, the writer working (null: idle), and what it was given. */
    private static final class Job {
        final AiLooks look;
        @Nullable AiWriter working;
        boolean web;
        long turn;

        Job(AiLooks look) {
            this.look = look;
        }
    }

    private final ChatService svc;
    private final String window;
    private final Box box;
    private final WindowState place;
    private final Toasts toasts;
    private final Executor work;
    private final Supplier<Supplier<AiWriter>> replyWriters;
    private final Supplier<Supplier<AiWriter>> fixWriters;
    /** What hears the buttons and lines change: the window's writing, while it listens. */
    private volatile @Nullable Runnable changed;
    /** The AI's draft in each chat, to compare with what's sent. */
    private final DraftTracker drafts = Core.assistant().drafts();
    private final Job draft = new Job(AiLooks.REPLY);
    private final Job fix = new Job(AiLooks.FIX);
    /** What each chat's box holds, as the window last told it. Guarded by this. */
    private final Map<String, String> texts = new HashMap<>();
    private volatile @Nullable Consumer<Writing.BoxText> onText;
    /**
     * A draft or correction offered to the box, and where it goes if the window had already left its chat; turned down
     * (guarded by AiWriting.this) once the window said so.
     */
    private static final class Offer {
        final Writing.BoxText text;
        final Runnable elsewhere;
        boolean turnedDown;

        Offer(Writing.BoxText text, Runnable elsewhere) {
            this.text = text;
            this.elsewhere = elsewhere;
        }
    }
    /**
     * The last offered to each chat's box, the chat the core thought shown: the window's moves reach the core after it,
     * so the window may turn one down. Guarded by this.
     */
    private final Map<String, Offer> offered = new HashMap<>();
    /** Those turned down before the core heard the window leave their chat, by chat: they go once it hears. Guarded by this. */
    private final Map<String, Offer> leftBehind = new HashMap<>();

    /** {@code writers}: the draft's and the correction's programs ({@link AiWriter#real} but in tests). */
    AiWriting(ChatService svc, String window, Box box, WindowState place, Toasts toasts, Executor work,
              Supplier<Supplier<AiWriter>> replyWriters, Supplier<Supplier<AiWriter>> fixWriters) {
        this.svc = svc;
        this.window = window;
        this.box = box;
        this.place = place;
        this.toasts = toasts;
        this.work = work;
        this.replyWriters = replyWriters;
        this.fixWriters = fixWriters;
    }

    void onChanged(@Nullable Runnable listener) {
        changed = listener;
    }

    private void changed() {
        Runnable l = changed;
        if (l != null) l.run();
    }

    void onText(@Nullable Consumer<Writing.BoxText> listener) {
        onText = listener;
    }

    /** The buttons, none with the AI off. */
    synchronized List<Writing.AiButton> buttons() {
        if (!Core.ai().enabled()) return List.of();
        List<Writing.AiButton> out = new ArrayList<>();
        for (Job j : List.of(draft, fix)) {
            boolean busy = j.working != null;
            out.add(new Writing.AiButton(j.look.id(), j.look.icon(), busy ? j.look.cancel() : j.look.idle(), busy));
        }
        return List.copyOf(out);
    }

    /**
     * What each is working on, with the program's name: asked only then, since finding which program writes may look
     * on the disk and in a login shell, and every draw of the box reads this. Named outside the lock: the AI's own
     * thread, ending a job, waits on it.
     */
    List<Writing.Working> working() {
        record Busy(AiLooks look, boolean web) {}
        List<Busy> busy = new ArrayList<>();
        synchronized (this) {
            for (Job j : List.of(draft, fix)) if (j.working != null) busy.add(new Busy(j.look, j.web));
        }
        if (busy.isEmpty()) return List.of();
        String engine = Core.ai().programLabel(Core.ai().program());
        return busy.stream().map(b -> new Writing.Working(b.look().id(), b.web() ? b.look().searching(engine) : b.look().working(engine))).toList();
    }

    /** Button {@code id} pressed: starts, or cancels the one working. Unknown ids do nothing. */
    void press(String chatId, String id, String text) {
        if (!Core.ai().enabled()) return;
        if (AiLooks.REPLY.id().equals(id)) start(draft, chatId, text);
        else if (AiLooks.FIX.id().equals(id)) start(fix, chatId, text);
    }

    /** "Reply with AI": the box replies to the message, and a draft starts, unless one is working. */
    void replyWithAi(String chatId, String messageId, String text) {
        box.reply(chatId, messageId);
        boolean idle;
        synchronized (this) {
            idle = draft.working == null;
        }
        if (idle && Core.ai().enabled()) start(draft, chatId, text);
    }

    private void start(Job job, String chatId, String text) {
        AiWriter cancel = null;
        Runnable task = null;
        synchronized (this) {
            texts.put(chatId, text);
            if (job.working != null) {
                cancel = job.working;
            } else {
                task = job == draft ? draftTask(chatId, text) : fixTask(chatId, text);
            }
        }
        if (cancel != null) cancel.cancel();
        else if (task != null) {
            changed();
            work.execute(task);
        }
    }

    /** Guarded by this: the draft's run, or one that says there's nothing to answer. */
    private Runnable draftTask(String chatId, String idea) {
        List<Message> chat = List.copyOf(svc.messages(chatId));
        if (chat.isEmpty()) return () -> say(draft.look.nothing());
        Message target = box.replyTarget(chatId);
        Message editing = box.editTarget(chatId); // a message of mine being edited: rewritten, never answered
        // A rewrite leaves [brackets] as they are: no web, whatever the message being edited says.
        boolean web = editing == null && Core.assistant().hasGaps(idea);
        AiWriter w = web ? replyWriters.get().get().searching() : replyWriters.get().get();
        long turn = begin(draft, w, web);
        return () -> {
            // The notes a reply would answer have nothing to do with a message being rewritten.
            List<Message> toHear = editing == null && Core.ai().hearVoiceNotes() ? Core.assistant().voiceNotesToHear(chat, target)
                    : List.of();
            StyleStore style = Core.style();
            Map<String, String> heard = Hearing.heard(chat, toHear);
            List<StyleCorrection> examples = style.examples(chatId, EXAMPLES);
            // The style learned so far: learning takes a call of its own (~10 s), so it comes after the draft (learnFrom).
            String prompt = editing != null ? Core.assistant().editPrompt(chat, editing, idea, heard, style.text(), examples)
                    : Core.assistant().replyPrompt(chat, target, idea, heard, style.text(), examples);
            String result = write(draft, turn, w, prompt);
            if (result == null) return;
            if (editing == null) drafted(chatId, result);
            else rewritten(chatId, editing, result);
        };
    }

    /** Guarded by this: only what's written goes, not the chat nor the instructions for replies. */
    private Runnable fixTask(String chatId, String sent) {
        if (sent.isBlank()) return () -> say(fix.look.nothing());
        AiWriter w = fixWriters.get().get();
        long turn = begin(fix, w, false);
        return () -> {
            String result = write(fix, turn, w, Core.assistant().fixPrompt(sent));
            if (result != null) fixed(chatId, sent, result);
        };
    }

    /** Guarded by this. */
    private long begin(Job job, AiWriter w, boolean web) {
        job.working = w;
        job.web = web;
        return ++job.turn;
    }

    /** The writer's answer (null: cancelled or failed, said), the job idle again. */
    private @Nullable String write(Job job, long turn, AiWriter w, String prompt) {
        String text = null;
        String failure = null;
        try {
            text = w.write(prompt);
        } catch (AiFailure e) {
            failure = e.getMessage();
        } catch (RuntimeException e) {
            failure = app.unichat.support.Errors.message(e);
        }
        synchronized (this) {
            if (job.turn == turn) job.working = null;
        }
        changed();
        if (failure != null) say(failure);
        else if (text != null) Core.ai().playReady(); // the person may be in another window meanwhile
        return failure == null ? text : null;
    }

    /** A draft for {@code forChat}: into its box when shown, else that chat's draft, since what was written there was its idea. */
    private void drafted(String forChat, String text) {
        drafts.drafted(forChat, text); // what's sent instead teaches how the person writes
        learnFrom(forChat, List.copyOf(svc.messages(forChat)));
        if (!forChat.equals(box.shown())) {
            draftedElsewhere(forChat, text);
            return;
        }
        int[] gap = Core.assistant().firstGap(text); // one it couldn't fill: selected, to type it in
        offer(new Writing.BoxText(forChat, text, gap == null ? text.length() : gap[0], gap == null ? text.length() : gap[1]),
                I18n.t("composer.draftReady", KeyNames.key("Z")), () -> draftedElsewhere(forChat, text));
    }

    /** A draft for a chat not shown: its draft now, since what was written there was its idea. */
    private void draftedElsewhere(String forChat, String text) {
        place.setDraft(forChat, text);
        say(I18n.t("composer.draftElsewhere"));
    }

    /**
     * {@code editing} rewritten: into the box only while it still edits that message in the chat shown. Anywhere else
     * it would go out as a new message, or over another one; never a reply's draft (an edit is sent as an edit).
     */
    private void rewritten(String forChat, Message editing, String text) {
        Writing.BoxText t = new Writing.BoxText(forChat, text, text.length(), text.length(), editing.id());
        if (!forChat.equals(box.shown()) || !fits(t)) say(I18n.t("composer.rewriteGone"));
        else put(t); // the window asks again as it applies it (applying), which says how it went: an Esc may come meanwhile
        learnFrom(forChat, List.copyOf(svc.messages(forChat)));
    }

    /** The window, showing {@code shownChat}, applies {@code t} now: whether it may; for a rewrite, said either way. */
    boolean applying(Writing.BoxText t, @Nullable String shownChat) {
        boolean here = t.chatId().equals(shownChat);
        Offer turnedDown = null;
        synchronized (this) {
            Offer o = offered.get(t.chatId());
            if (o != null && o.text.equals(t)) {
                offered.remove(t.chatId());
                o.turnedDown = !here;
                // Turned down while the core still has the window there: it goes once the core hears the move (opened).
                if (!here && t.chatId().equals(box.shown())) leftBehind.put(t.chatId(), o);
                else if (!here) turnedDown = o;
            }
        }
        if (turnedDown != null) turnedDown.elsewhere.run();
        if (t.rewrites() == null) return here;
        boolean fits = here && fits(t);
        say(fits ? I18n.t("composer.draftReady", KeyNames.key("Z")) : I18n.t("composer.rewriteGone"));
        return fits;
    }

    /** Whether {@code t} still fits: a rewrite only while the box edits that message. */
    private boolean fits(Writing.BoxText t) {
        String id = t.rewrites();
        if (id == null) return true;
        Message now = box.editTarget(t.chatId());
        return now != null && now.id().equals(id);
    }

    /** Replaces the text only if it's still what was sent: the person may have kept writing. ⌘Z brings it back. */
    private void fixed(String forChat, String sent, String result) {
        String corrected = Core.assistant().keepWrapping(sent, result);
        if (!forChat.equals(box.shown())) {
            fixedElsewhere(forChat, sent, corrected);
            return;
        }
        String now;
        synchronized (this) {
            now = texts.getOrDefault(forChat, sent);
        }
        if (!now.equals(sent)) say(I18n.t("composer.fixChanged"));
        else if (corrected.equals(sent.strip())) say(I18n.t("composer.fixNothing"));
        else {
            offer(new Writing.BoxText(forChat, corrected, corrected.length(), corrected.length()),
                    I18n.t("composer.fixed", KeyNames.key("Z")), () -> fixedElsewhere(forChat, sent, corrected));
        }
    }

    /** A correction for a chat not shown: its draft, only if that's still what was corrected (it may have changed). */
    private void fixedElsewhere(String forChat, String sent, String corrected) {
        if (sent.equals(place.draft(forChat))) {
            place.setDraft(forChat, corrected);
            say(I18n.t("composer.fixedElsewhere"));
        }
    }

    /**
     * Puts {@code t} in the box and says {@code ready}, unless the window turned it down meanwhile (it had left the
     * chat): then {@code elsewhere}, which says where it went.
     */
    private void offer(Writing.BoxText t, String ready, Runnable elsewhere) {
        Offer o = new Offer(t, elsewhere);
        synchronized (this) {
            if (onText != null) offered.put(t.chatId(), o); // none listening: none to turn it down
        }
        put(t);
        boolean turnedDown;
        synchronized (this) {
            turnedDown = o.turnedDown;
        }
        if (!turnedDown) say(ready);
    }

    private void put(Writing.BoxText t) {
        synchronized (this) {
            texts.put(t.chatId(), t.text());
        }
        Consumer<Writing.BoxText> l = onText;
        if (l != null) l.accept(t);
    }

    /**
     * {@code chatId}'s draft came from another computer ({@code was} before): into the box at once when it shows that
     * chat and holds what it was, never over what the person typed here since (theirs is newer, and goes as a change).
     */
    void cameElsewhere(String chatId, String was, String now) {
        synchronized (this) {
            if (!chatId.equals(box.shown()) || !texts.getOrDefault(chatId, was).equals(was)) return;
        }
        put(new Writing.BoxText(chatId, now, now.length(), now.length()));
    }

    /** What the box holds changed: a draft thrown away is forgotten. */
    void typed(String chatId, String text) {
        synchronized (this) {
            texts.put(chatId, text);
        }
        if (text.isBlank()) drafts.forget(chatId);
    }

    /** {@code text} was sent in {@code chatId}: if it came from a draft, how it was changed teaches how the person writes. */
    void sent(String chatId, String text) {
        synchronized (this) {
            texts.remove(chatId);
        }
        List<Message> chat = List.copyOf(svc.messages(chatId)); // what it answered goes with it
        StyleCorrection c = drafts.corrected(chatId, text, chat);
        if (c != null) work.execute(() -> {
            StyleStore style = Core.style();
            style.addCorrection(c);
            style.writtenByAi(c.sent()); // came from a draft: not to be learned from as their own writing
            learnFrom(chatId, chat); // now, not at the next draft
        });
    }

    /** The window shows {@code chatId}: the voice notes a draft would answer are heard now. */
    void opened(@Nullable String chatId) {
        List<Runnable> go = new ArrayList<>();
        synchronized (this) {
            for (var it = leftBehind.entrySet().iterator(); it.hasNext(); ) {
                var e = it.next();
                if (!e.getKey().equals(chatId)) {
                    go.add(e.getValue().elsewhere);
                    it.remove();
                }
            }
        }
        go.forEach(Runnable::run);
        if (chatId != null && Core.ai().enabled() && Core.ai().hearVoiceNotes()) {
            List<Message> chat = List.copyOf(svc.messages(chatId));
            work.execute(() -> Hearing.ahead(chat));
        }
    }

    /**
     * After a draft (never before: it would wait ~10 s) and once a corrected draft is sent, the program updates how the
     * person writes from what's new in that chat; nothing when learning is off.
     */
    private static void learnFrom(String chatId, List<Message> chat) {
        if (Core.ai().learnStyle()) Core.assistant().learn(chatId, chat);
    }

    /** The window went: whatever is working stops. */
    void gone() {
        onText = null;
        changed = null;
        List<AiWriter> stop = new ArrayList<>();
        List<Runnable> go;
        synchronized (this) {
            offered.clear();
            go = leftBehind.values().stream().map(o -> o.elsewhere).toList(); // the window left their chats by going
            leftBehind.clear();
            for (Job j : List.of(draft, fix)) {
                AiWriter w = j.working;
                if (w != null) stop.add(w);
                j.working = null;
                j.turn++;
            }
        }
        stop.forEach(AiWriter::cancel);
        go.forEach(Runnable::run);
    }

    private void say(String text) {
        toasts.tell(window, text);
    }
}
