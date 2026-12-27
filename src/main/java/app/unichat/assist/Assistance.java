package app.unichat.assist;

import app.unichat.api.AiProgram;
import app.unichat.api.Assistant;
import app.unichat.api.DraftTracker;
import app.unichat.api.StyleCorrection;
import app.unichat.model.Message;
import org.jspecify.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/** The window's AI: this package's prompts, programs and learning, with the person's choices from {@link AiSettings}. */
public final class Assistance implements Assistant {
    /** The program learning runs: the core's own, never one a window hands over. */
    private final java.util.function.Supplier<AiProgram> learner;

    /** Learning with the person's chosen program, without the folder or the web. */
    public Assistance() {
        this.learner = () -> run(false, false);
    }

    /** Learning with {@code learner} (tests: a stand-in for the AI). */
    public Assistance(java.util.function.Supplier<AiProgram> learner) {
        this.learner = learner;
    }

    @Override
    public AiProgram run(boolean readFolder, boolean web) {
        ReplyWriter writer = new ReplyWriter();
        AiEngine engine = AiSettings.engine();
        Path folder = readFolder ? AiSettings.folder() : null;
        return new AiProgram() {
            @Override public @Nullable String write(String prompt) throws app.unichat.api.AiFailure { return writer.write(engine, folder, prompt, web); }

            @Override public void cancel() { writer.cancel(); }
        };
    }

    @Override
    public String replyPrompt(List<Message> chat, @Nullable Message target, String idea, Map<String, String> heard, String style,
                              List<StyleCorrection> examples) {
        return ReplyPrompt.build(AiSettings.instructions(), AiSettings.folder() != null, chat, target, idea, heard, style, examples);
    }

    @Override
    public String editPrompt(List<Message> chat, Message editing, String text, Map<String, String> heard, String style,
                             List<StyleCorrection> examples) {
        return EditPrompt.build(AiSettings.instructions(), AiSettings.folder() != null, chat, editing, text, heard, style, examples);
    }

    @Override public String fixPrompt(String text) { return FixPrompt.build(text); }

    @Override public String keepWrapping(String original, String fixed) { return FixPrompt.keepWrapping(original, fixed); }

    @Override public boolean addsWhatWasntThere(String original, String fixed) { return FixPrompt.addsWhatWasntThere(original, fixed); }

    @Override public List<Message> voiceNotesToHear(List<Message> chat, @Nullable Message target) { return ReplyPrompt.voiceNotesToHear(chat, target); }

    @Override public boolean hasGaps(@Nullable String idea) { return ReplyPrompt.hasGaps(idea); }

    @Override public int @Nullable [] firstGap(@Nullable String text) { return ReplyPrompt.firstGap(text); }

    @Override
    public void learn(String chatId, List<Message> chat) {
        var _ = StyleLearning.shared().request(chatId, chat, learner.get());
    }

    @Override public DraftTracker drafts() { return new DraftCorrections(); }
}
