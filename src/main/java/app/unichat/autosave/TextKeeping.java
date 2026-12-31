package app.unichat.autosave;

import app.unichat.model.KeptLine;

import app.unichat.model.SavedText;

import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.SaveKind;
import app.unichat.service.ChatPreferences;
import app.unichat.service.ChatReader;
import app.unichat.support.I18n;

import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;

/**
 * Keeping what chats say ({@link SaveKind#TEXTS}), to read later what was deleted. What a chat says is taken the moment
 * it changes, on the caller's thread, and written on a thread of its own: behind a video downloading, a message deleted a
 * minute later would be gone before its turn. The chat's readable copy ({@link TextCopy}) is made again shortly after
 * anything new, this computer's or another's ({@link #arrived}).
 */
final class TextKeeping {
    /**
     * How long looking at a deleted message waits for the cloud to bring what the person's other computers kept: enough
     * for a round of small files, short enough that without a network the copy here is shown soon.
     */
    static final Duration FETCH_WAIT = Duration.ofSeconds(8);

    private final ChatPreferences prefs;
    private final ChatReader chats;
    private final TextLog log;
    private final Duration settle;
    private final Duration fetchWait;
    private final AutoSave.Progress progress;
    private final ScheduledExecutorService worker = app.unichat.support.Threads.oneTimer("autosave-texts"); // one per service: none held idle
    /** Chats whose readable copy is due to be made again. */
    private final Set<String> copyDue = ConcurrentHashMap.newKeySet();
    /** What was kept is due to go up. */
    private final java.util.concurrent.atomic.AtomicBoolean sendDue = new java.util.concurrent.atomic.AtomicBoolean();
    /** Chats whose copy failed and was told: told again only after it worked. Worker only. */
    private final Set<String> failing = new HashSet<>();
    /** By chat, the portable key its files were moved to since start ({@link #textId}). Worker only. */
    private final java.util.Map<String, String> moved = new java.util.HashMap<>();
    /** A look through every chat's key ({@link #moveKnown}) is queued: the chat list changes often, one is enough. */
    private final java.util.concurrent.atomic.AtomicBoolean moveDue = new java.util.concurrent.atomic.AtomicBoolean();
    private volatile Runnable written = () -> { };
    /**
     * What the person wrote before the AI corrected it (it never went out), oldest first: the first version of the
     * message that went instead, once it's here. The newest few: one that never comes is let go.
     */
    private final java.util.Deque<Written> wrote = new java.util.ArrayDeque<>();
    private static final int WROTE = 50;

    /**
     * What went ({@code sent}), what had been written, when, and my messages the chat had before it went: one of those
     * saying the same (yesterday's "Vale." from the phone) is never it.
     */
    private record Written(String chatId, String sent, String text, Instant at, Set<String> before) {}
    private volatile Supplier<CompletableFuture<?>> fetch = () -> CompletableFuture.completedFuture(null);

    /**
     * @param settle how long after a change the readable copy is made again and what was kept goes up: a busy chat's
     *               messages make one copy and one upload of its month's file, not one each
     * @param fetchWait {@link #FETCH_WAIT} (tests pass zero)
     */
    TextKeeping(ChatPreferences prefs, ChatReader chats, TextLog log, Duration settle, Duration fetchWait, AutoSave.Progress progress) {
        this.fetchWait = fetchWait;
        this.prefs = prefs;
        this.chats = chats;
        this.log = log;
        this.settle = settle;
        this.progress = progress;
    }

    /**
     * {@code written}: runs after this computer wrote something (so it goes up now); {@code fetch}: brings what the other
     * computers kept, asked before looking at a message.
     */
    void setSync(Runnable onWritten, Supplier<CompletableFuture<?>> fetcher) {
        this.written = onWritten;
        this.fetch = fetcher;
    }

    /**
     * {@code sent} went in {@code chatId} in place of {@code written}, which the AI corrected before it went: kept as
     * that message's first version once it's here, so every version of what was said can be seen.
     */
    void wroteBefore(String chatId, String sent, String drafted) {
        if (!Wanted.of(prefs, chatId).mine().contains(SaveKind.TEXTS)) return; // not kept: nothing to hold for later
        Set<String> before = new HashSet<>();
        for (Message m : chats.messages(chatId)) if (m.outgoing()) before.add(m.id());
        synchronized (wrote) {
            wrote.addLast(new Written(chatId, sent.strip(), drafted, Instant.now(), before));
            if (wrote.size() > WROTE) wrote.removeFirst();
        }
    }

    /** The first written text waiting for {@code m} (mine, new since it was written, saying what went); taken. */
    private @Nullable Written takeWritten(Message m) {
        synchronized (wrote) {
            for (java.util.Iterator<Written> it = wrote.iterator(); it.hasNext(); ) {
                Written w = it.next();
                if (w.chatId().equals(m.chatId()) && w.sent().equals(m.body().strip()) && !w.before().contains(m.id())) {
                    it.remove();
                    return w;
                }
            }
            return null;
        }
    }

    /** {@code chatId}'s messages changed: what they say now is taken here and now, and written on the texts thread. */
    void changed(String chatId) {
        Wanted wanted = Wanted.of(prefs, chatId);
        if (!wanted.texts()) return;
        Instant now = Instant.now();
        List<SavedText> said = new java.util.ArrayList<>();
        for (Message m : chats.messages(chatId)) {
            SavedText t = wanted.of(m).contains(SaveKind.TEXTS) ? SavedText.of(m, now) : null;
            if (t == null) continue;
            Written w = m.outgoing() ? takeWritten(m) : null;
            if (w != null) said.add(new SavedText(t.id(), t.chatId(), t.at(), w.at(), t.from(), t.fromId(), true, w.text(), true));
            said.add(t);
        }
        if (said.isEmpty()) return;
        worker.execute(() -> keep(chatId, said));
    }

    /** The other computers' files of these chats (their keys) changed: their readable copies are made again. */
    void arrived(Set<String> keys) {
        for (Chat c : chats.chats()) {
            if (keys.contains(TextLog.key(TextLog.textId(c))) && Wanted.of(prefs, c.id()).texts()) copySoon(c.id());
        }
    }

    /**
     * Every version of {@code m} kept by any of the person's computers, oldest first, after asking the cloud for what's
     * new (at most {@code fetchWait}, {@link #FETCH_WAIT}; without it, what's here); empty: there's no copy.
     */
    CompletableFuture<List<SavedText>> said(Message m) {
        CompletableFuture<?> fresh;
        try {
            fresh = fetch.get();
        } catch (RuntimeException e) {
            fresh = CompletableFuture.completedFuture(null);
        }
        // allOf: the same ending, as a typed future (a lambda on a CompletableFuture<?> is misread by CodeQL's unused-parameter)
        return CompletableFuture.allOf(fresh).handle((_, _) -> null).completeOnTimeout(null, fetchWait.toMillis(), TimeUnit.MILLISECONDS)
                .thenApplyAsync(x -> {
                    try {
                        return log.versions(textId(m.chatId()), m.id());
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                }, worker);
    }

    /**
     * What every computer kept of {@code chat} that was sent before {@code before}: each message's latest version, oldest
     * first, where it came from; never what was only written (it never went out), and a message kept by two computers
     * (an id of each server's) once. Read on the texts thread.
     */
    CompletableFuture<List<KeptLine>> olderThan(Chat chat, Instant before) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return older(log.lines(TextLog.textId(chat)), before);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }, worker);
    }

    /** Of {@code lines} ({@link TextLog#lines}), each message's latest version sent before {@code before}, as said. */
    static List<KeptLine> older(List<KeptLine> lines, Instant before) {
        java.util.Map<String, KeptLine> latest = new java.util.LinkedHashMap<>();
        for (KeptLine l : lines) {
            if (l.text().at().isBefore(before) && !l.text().written()) latest.put(l.text().id(), l); // later versions come later
        }
        // The same message on two servers has two ids: sent at the same moment saying the same, it's one.
        java.util.Map<String, KeptLine> once = new java.util.LinkedHashMap<>();
        for (KeptLine l : latest.values()) once.putIfAbsent(l.text().at() + "\n" + l.text().text(), l);
        return once.values().stream().sorted(java.util.Comparator.comparing(l -> l.text().at())).toList();
    }

    /**
     * For tests (a zero {@code settle}): runs {@code then} once everything asked so far is done, and what that set off (a
     * copy or an upload due now): the second turn comes after what the first one's jobs scheduled.
     */
    void afterPending(Runnable then) {
        worker.execute(() -> worker.execute(then));
    }

    private void keep(String chatId, List<SavedText> said) {
        try {
            if (!log.record(textId(chatId), said)) return;
            failing.remove(chatId);
            copySoon(chatId);
            sendSoon();
        } catch (IOException e) {
            tellFailed(chatId, e, AutoSave.textsDir());
        }
    }

    /** What was kept here goes up after {@code settle}: once for everything until then. */
    private void sendSoon() {
        if (sendDue.compareAndSet(false, true)) {
            var _ = worker.schedule(() -> {
                sendDue.set(false);
                written.run();
            }, settle.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    /**
     * Every chat whose portable key is known moves its files to it now, not at its next message: the person's other
     * computer is waiting for them under that name. Called as the chat list changes (the keys come with the sync).
     */
    void moveKnown() {
        if (!moveDue.compareAndSet(false, true)) return;
        worker.execute(() -> {
            moveDue.set(false);
            for (Chat c : chats.chats()) {
                // once: it knows what moved; a chat with nothing here has nothing to move (thousands of them, by default)
                if (c.textKey() != null && Wanted.of(prefs, c.id()).texts() && holds(c.id())) textId(c.id());
            }
        });
    }

    /** Whether this computer has files of {@code chatId}; one it can't tell is tried ({@link #textId} logs why). Worker only. */
    private boolean holds(String chatId) {
        try {
            return log.holds(chatId);
        } catch (IOException _) {
            return true;
        }
    }

    /**
     * The id {@code chatId}'s texts are kept under ({@link TextLog#textId}). The first time it's a portable key (or
     * another one), this computer's files move there ({@link TextLog#moveTo}), go up and remake the readable copy: the
     * other computers then find them under a name they know. A move that fails is logged and tried again later; it
     * never stops keeping. Worker only.
     */
    private String textId(String chatId) {
        Chat chat = chats.chat(chatId);
        String id = chat == null ? chatId : TextLog.textId(chat);
        if (id.equals(chatId) || id.equals(moved.get(chatId))) return id;
        try {
            if (log.moveTo(chatId, id)) {
                copySoon(chatId); // its readable copy takes the new name
                sendSoon();
            }
            moved.put(chatId, id); // only once moved: a move that failed is tried again
        } catch (IOException e) {
            System.err.println("Auto-save: the texts of " + chatId + " not moved to their portable key yet: "
                    + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return id;
    }

    private void copySoon(String chatId) {
        if (copyDue.add(chatId)) { var _ = worker.schedule(() -> copy(chatId), settle.toMillis(), TimeUnit.MILLISECONDS); }
    }

    /**
     * The chat's readable copy, in its folder: only where it saves files or its texts were chosen. Kept by default
     * alone, a chat's texts stay in the data folder: thousands of chats made no folders in Downloads.
     */
    private void copy(String chatId) {
        copyDue.remove(chatId);
        Chat chat = chats.chat(chatId);
        if (chat == null || !(Wanted.of(prefs, chatId).files() || prefs.textsChosen(chatId))) return;
        try {
            TextCopy.write(chat, log.merged(textId(chatId)));
            failing.remove(chatId);
        } catch (IOException e) {
            tellFailed(chatId, e, SaveFolders.of(chat));
        }
    }

    /**
     * Logged each time, told once until it works again: a full disk would tell it at every message. {@code where}: the
     * folder it was writing to, whose space and permission say why.
     */
    private void tellFailed(String chatId, IOException e, java.nio.file.Path where) {
        Chat chat = chats.chat(chatId);
        System.err.println("Auto-save: the texts of " + chatId + " not kept: " + e);
        if (chat == null || !failing.add(chatId)) return;
        progress.failed(I18n.t("autosave.texts.what"), chat, null, AutoSave.why(e, where, null));
    }
}
