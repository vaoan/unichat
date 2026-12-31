package app.unichat.assist;

import app.unichat.api.StyleStore;

import app.unichat.api.StyleDiff;

import app.unichat.api.LastLearned;

import app.unichat.api.StyleCorrection;

import app.unichat.settings.Settings;
import app.unichat.support.SafeFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;

/**
 * What's known of how the person writes ({@code writing-style.md}, which travels with them) and the corrections to
 * drafts not learned from yet ({@code writing-style-corrections.json}; the last {@link #MAX_PENDING}, which travel too:
 * whichever computer learns from one first uses it up on all of them) and those learned from ({@code
 * writing-style-learned.json}, the last {@link #MAX_LEARNED}, travelling too), with the versions learning replaced
 * ({@link StyleHistory}).
 */
public final class WritingStyle implements StyleStore {
    static final int MAX_PENDING = 20;
    /** Corrections once learned from, kept as examples for drafts. */
    static final int MAX_LEARNED = 40;
    private static final int MAX_AI_TEXTS = 200;
    private static @Nullable WritingStyle instance;

    private final Path styleFile;
    private final Corrections pending;
    private final Corrections learned;
    private final StyleHistory history;
    /** Per chat, the newest message of mine already learned from; kept in memory, so a restart learns once again. */
    private final Map<String, String> learnedUpTo = new ConcurrentHashMap<>();
    /** What was sent from drafts lately; in memory. */
    private final Set<String> aiTexts = new LinkedHashSet<>();

    WritingStyle(Path dir) { this(dir, Clock.systemUTC()); }

    WritingStyle(Path dir, Clock clock) {
        history = new StyleHistory(dir.resolve(StyleHistory.FOLDER), clock);
        styleFile = dir.resolve("writing-style.md");
        pending = new Corrections(dir.resolve("writing-style-corrections.json"), MAX_PENDING, clock);
        learned = new Corrections(dir.resolve("writing-style-learned.json"), MAX_LEARNED, clock);
    }

    /** The style kept in {@code dir} (tests of another package: a computer of their own). */
    public static WritingStyle in(Path dir) {
        return new WritingStyle(dir);
    }

    public static synchronized WritingStyle get() {
        if (instance == null) instance = new WritingStyle(Settings.get().dir());
        return instance;
    }

    /** Empty when nothing was learned yet. */
    @Override
    public synchronized String text() {
        try {
            return Files.exists(styleFile) ? Files.readString(styleFile, StandardCharsets.UTF_8) : "";
        } catch (IOException e) {
            return "";
        }
    }

    @Override
    public synchronized void save(String text) {
        write(styleFile, text == null ? "" : text);
    }

    /** What the person sent instead of {@code draft}; the same text, give or take spaces, teaches nothing. */
    public void addCorrection(String draft, String sent) { addCorrection(new StyleCorrection(draft, sent)); }

    /** As {@link #addCorrection(String, String)}, with what the draft answered. */
    @Override
    public synchronized void addCorrection(StyleCorrection c) {
        String draft = c.draft();
        String sent = c.sent();
        if (draft == null || sent == null || draft.strip().equals(sent.strip())) return;
        pending.add(new StyleCorrection(draft.strip(), sent.strip(), c.context(), c.chatId()));
    }

    /** Oldest first. A copy. */
    public synchronized List<StyleCorrection> pending() {
        return pending.all();
    }

    /**
     * {@code done} were learned from: kept as examples for drafts (once: one learned on another computer meanwhile is
     * there already), no longer pending (by what they say, as another computer's round may have changed the list).
     */
    public synchronized void used(List<StyleCorrection> done) {
        for (StyleCorrection c : done) {
            String k = key(c);
            pending.remove(k);
            if (!learned.has(k)) learned.add(c);
        }
    }

    /**
     * Up to {@code max} corrections for a draft in {@code chatId}: that chat's first, then the rest, newest first each,
     * learned from or still pending. Learned ones were dropped before, and drafts only ever saw the style's summary.
     */
    @Override
    public synchronized List<StyleCorrection> examples(String chatId, int max) {
        List<StyleCorrection> all = new ArrayList<>(learned.all());
        all.addAll(pending.all());
        java.util.Collections.reverse(all);
        List<StyleCorrection> out = new ArrayList<>();
        for (StyleCorrection c : all) if (out.size() < max && chatId != null && chatId.equals(c.chatId())) out.add(c);
        for (StyleCorrection c : all) if (out.size() < max && !out.contains(c)) out.add(c);
        return out;
    }

    /**
     * The corrections learned from, as the cloud carries them to the person's other computers (each known by what was
     * drafted and what was sent, with when it was learned).
     */
    public synchronized Map<String, com.fasterxml.jackson.databind.JsonNode> learnedEntries() {
        return learned.entries();
    }

    /**
     * Another computer's learned corrections taken in (a null value takes one away), the newest {@link #MAX_LEARNED} by
     * when they were learned kept; one waiting here goes, never learned here again.
     */
    public synchronized boolean adoptLearned(Map<String, com.fasterxml.jackson.databind.@Nullable JsonNode> changes) {
        boolean waited = false;
        for (var e : changes.entrySet()) {
            var v = e.getValue();
            if (v != null && learned.isOne(v, e.getKey())) waited |= pending.remove(e.getKey()); // never for one that isn't
        }
        return learned.adopt(changes, k -> false) || waited;
    }

    /** Whether a learned correction missing here was taken away here ({@link Corrections#knows}). */
    public synchronized boolean learnedKnows(String key) {
        return learned.knows(key);
    }

    /**
     * The corrections not learned from yet, as the cloud carries them (each known by what was drafted and what was sent,
     * with when it was made): any computer may learn from them, the first to do so uses them up everywhere ({@link
     * #used}, a removal).
     */
    public synchronized Map<String, com.fasterxml.jackson.databind.JsonNode> pendingEntries() {
        return pending.entries();
    }

    /**
     * Another computer's pending corrections taken in (a null value: learned or forgotten there, so no longer pending
     * here), never one already learned here; the newest {@link #MAX_PENDING} by when they were made kept. Whether any changed.
     */
    public synchronized boolean adoptPending(Map<String, com.fasterxml.jackson.databind.@Nullable JsonNode> changes) {
        return pending.adopt(changes, learned::has);
    }

    /** Whether a pending correction missing here was taken away here ({@link Corrections#knows}). */
    public synchronized boolean pendingKnows(String key) {
        return pending.knows(key);
    }

    /** The versions learning replaced, as the cloud carries them ({@link StyleHistory#entries}). */
    public synchronized Map<String, com.fasterxml.jackson.databind.JsonNode> historyEntries() {
        return history.entries();
    }

    public synchronized boolean adoptHistory(Map<String, com.fasterxml.jackson.databind.@Nullable JsonNode> changes) {
        return history.adopt(changes);
    }

    private static String key(StyleCorrection c) {
        return Corrections.key(c);
    }

    /** Everything learned and pending goes. */
    @Override
    public synchronized void forget() {
        save("");
        history.clear();
        pending.clear();
        learned.clear();
        learnedUpTo.clear();
        aiTexts.clear();
    }

    /** Sent from a draft: the AI's words, not the person's, so they're never learned from as their writing. */
    @Override
    public synchronized void writtenByAi(@Nullable String text) {
        if (text == null) return;
        aiTexts.add(text.strip());
        while (aiTexts.size() > MAX_AI_TEXTS) aiTexts.remove(aiTexts.iterator().next());
    }

    synchronized boolean isWrittenByAi(@Nullable String text) {
        return text != null && aiTexts.contains(text.strip());
    }

    /**
     * Saves what was learned, uses up the corrections it came from and marks the chat as learned, but only if the
     * file is still {@code readAs}: the person may have changed it by hand meanwhile (Ajustes), and that wins.
     */
    synchronized boolean commit(String readAs, String style, List<StyleCorrection> correctionsUsed, String chatId, @Nullable String newest) {
        if (!text().equals(readAs)) return false;
        history.replaced(readAs);
        save(style);
        used(correctionsUsed);
        learnedUpTo(chatId, newest);
        return true;
    }

    /** The last change learning made, against the file as it is now; null when there's none kept. */
    @Override
    public synchronized @Nullable LastLearned lastLearned() {
        StyleHistory.Version v = history.lastLearned();
        return v == null ? null : new LastLearned(v.when(), StyleDiff.between(v.text(), text()));
    }

    /**
     * Back to the version before the last learning; the one undone stays in the history (as undone), so nothing is
     * lost. False when there's nothing to undo.
     */
    @Override
    public synchronized boolean undoLast() {
        StyleHistory.Version v = history.lastLearned();
        if (v == null) return false;
        String previous = v.text();
        history.undone(text());
        save(previous);
        history.remove(v);
        return true;
    }

    @Nullable String learnedUpTo(String chatId) {
        return learnedUpTo.get(chatId);
    }

    void learnedUpTo(String chatId, @Nullable String messageId) {
        if (messageId != null) learnedUpTo.put(chatId, messageId);
    }

    /** Through a .part file, so a crash never leaves half a file. */
    private static void write(Path f, String text) {
        try {
            SafeFile.at(f, ".part").write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            System.err.println("Could not save " + f.getFileName() + ": " + e.getClass().getSimpleName());
        }
    }

    @Override public synchronized int pendingCount() { return pending.all().size(); }

    /** The window's style: whichever {@link #get} is, asked each time. */
    public static final StyleStore ROLE = new StyleStore() {
        @Override public String text() { return get().text(); }
        @Override public void save(String text) { get().save(text); }
        @Override public void forget() { get().forget(); }
        @Override public int pendingCount() { return get().pendingCount(); }
        @Override public boolean undoLast() { return get().undoLast(); }
        @Override public @Nullable LastLearned lastLearned() { return get().lastLearned(); }
        @Override public void addCorrection(StyleCorrection c) { get().addCorrection(c); }
        @Override public void writtenByAi(@Nullable String text) { get().writtenByAi(text); }
        @Override public List<StyleCorrection> examples(String chatId, int max) { return get().examples(chatId, max); }
    };
}
