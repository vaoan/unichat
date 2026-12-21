package app.unichat.api;

import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** The AI's draft in each chat, to tell what the person changed when they send it. */
public interface DraftTracker {
    void drafted(String chatId, String draft);

    /** The draft was thrown away. */
    void forget(@Nullable String chatId);

    /** {@code text} went in {@code chatId}: the correction it made to the draft there, if it came from one. */
    @Nullable StyleCorrection corrected(String chatId, @Nullable String text, List<Message> chat);
}
