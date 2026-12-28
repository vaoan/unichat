package app.unichat.api;

import org.jspecify.annotations.Nullable;

import java.util.List;

/** How the person writes, as learned from what they sent ({@code writing-style.md}) and the drafts they corrected. */
@CoreOnly
public interface StyleStore {
    /** Nothing learned, nothing kept: until the app sets the real one, and in tests. */
    StyleStore NONE = new StyleStore() {
        @Override public String text() { return ""; }
        @Override public void save(String text) { /* kept nowhere */ }
        @Override public void forget() { /* nothing kept */ }
        @Override public int pendingCount() { return 0; }
        @Override public boolean undoLast() { return false; }
        @Override public @Nullable LastLearned lastLearned() { return null; }
        @Override public void addCorrection(StyleCorrection c) { /* kept nowhere */ }
        @Override public void writtenByAi(@Nullable String text) { /* kept nowhere */ }
        @Override public List<StyleCorrection> examples(String chatId, int max) { return List.of(); }
    };

    /** The style as it's written down; empty before anything was learned. */
    String text();

    /** The person's own edit. */
    void save(String text);

    void forget();

    /** Corrections not yet learned from. */
    int pendingCount();

    /** Back to before the last learning; false when there's nothing to undo. */
    boolean undoLast();

    @Nullable LastLearned lastLearned();

    void addCorrection(StyleCorrection c);

    /** {@code text} came from a draft: not the person's own writing to learn from. */
    void writtenByAi(@Nullable String text);

    /** How earlier drafts were corrected, the chat's own first. */
    List<StyleCorrection> examples(String chatId, int max);
}
