package app.unichat.api;

import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** The AI that writes drafts and corrects texts: the prompts it gets, the program that runs them, and learning a style. */
@CoreOnly
public interface Assistant {
    /** Writes nothing: until the app sets the real one, and in tests. */
    Assistant NONE = new Assistant() {
        @Override public AiProgram run(boolean readFolder, boolean web) { return prompt -> { throw new AiFailure("no AI"); }; }
        @Override public String replyPrompt(List<Message> chat, @Nullable Message target, String idea, Map<String, String> heard, String style,
                                            List<StyleCorrection> examples) { return idea; }
        @Override public String editPrompt(List<Message> chat, Message editing, String text, Map<String, String> heard, String style,
                                           List<StyleCorrection> examples) { return text; }
        @Override public String fixPrompt(String text) { return text; }
        @Override public String keepWrapping(String original, String fixed) { return fixed; }
        @Override public boolean addsWhatWasntThere(String original, String fixed) { return false; }
        @Override public List<Message> voiceNotesToHear(List<Message> chat, @Nullable Message target) { return List.of(); }
        @Override public boolean hasGaps(@Nullable String idea) { return false; }
        @Override public int @Nullable [] firstGap(@Nullable String text) { return null; }
        @Override public void learn(String chatId, List<Message> chat) { /* nothing learns */ }
        @Override public DraftTracker drafts() {
            return new DraftTracker() {
                @Override public void drafted(String chatId, String draft) { /* nothing kept */ }
                @Override public void forget(@Nullable String chatId) { /* nothing kept */ }
                @Override public @Nullable StyleCorrection corrected(String chatId, @Nullable String text, List<Message> chat) { return null; }
            };
        }
    };

    /** The chosen program, reading the chosen folder ({@code readFolder}) and searching the web ({@code web}) if asked. */
    AiProgram run(boolean readFolder, boolean web);

    /**
     * The prompt for a draft answering {@code chat} ({@code target}: the message chosen, {@code idea}: what's written),
     * with what voice notes said ({@code heard}, by message id), the person's {@code style} and corrected drafts.
     */
    String replyPrompt(List<Message> chat, @Nullable Message target, String idea, Map<String, String> heard, String style,
                       List<StyleCorrection> examples);

    /**
     * The prompt that rewrites {@code editing}, a message of the person's being edited, from what the box holds now
     * ({@code text}): their own message improved, never a reply to it or to what came before it.
     */
    String editPrompt(List<Message> chat, Message editing, String text, Map<String, String> heard, String style,
                      List<StyleCorrection> examples);

    /** The prompt that corrects {@code text}: no learned style, whose habits must never keep a mistake. */
    String fixPrompt(String text);

    /** {@code fixed} with {@code original}'s quotes, code and links as they were. */
    String keepWrapping(String original, String fixed);

    /** Whether the correction adds what the text didn't say: it isn't one. */
    boolean addsWhatWasntThere(String original, String fixed);

    /** The voice notes a draft would answer, to transcribe first. */
    List<Message> voiceNotesToHear(List<Message> chat, @Nullable Message target);

    /** Whether the idea has gaps for the AI to leave ("[...]"). */
    boolean hasGaps(@Nullable String idea);

    /** The first gap the draft left, start and end; null with none. */
    int @Nullable [] firstGap(@Nullable String text);

    /** Learns how the person writes from what's new in the chat, with the core's own program; in the background, one at a time. */
    void learn(String chatId, List<Message> chat);

    /** A new tracker of each chat's draft. */
    DraftTracker drafts();
}
