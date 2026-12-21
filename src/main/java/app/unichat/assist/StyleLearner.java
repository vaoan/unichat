package app.unichat.assist;

import app.unichat.api.StyleDiff;

import app.unichat.api.StyleCorrection;

import app.unichat.api.AiProgram;

import app.unichat.api.AiFailure;

import app.unichat.model.Message;
import app.unichat.model.MessageType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * The first step of a draft: when there's something new (corrections to drafts, or messages of mine in the chat since
 * the last time), the AI program updates {@code writing-style.md} from it. Learning never stops the draft: whatever
 * goes wrong, the draft gets the file as it was.
 */
public final class StyleLearner {
    /** My last messages of the chat that are read each time. */
    static final int MY_MESSAGES = 30;
    private static final Duration TIMEOUT = Duration.ofMinutes(2);

    /** One learning at a time: they all share the file. Not the file's own lock, which the AI call would hold for minutes. */
    private static final Object LEARNING = new Object();

    private final WritingStyle store;
    private final AiProgram program;

    public StyleLearner(WritingStyle store, AiProgram program) {
        this.store = store;
        this.program = program;
    }

    /** The person's program, with no folder to read (as a fix). */
    public static AiProgram program(AiEngine engine) {
        ReplyWriter writer = new ReplyWriter(TIMEOUT);
        return new AiProgram() {
            @Override public @Nullable String write(String prompt) throws AiFailure { return writer.write(engine, null, prompt); }

            @Override public void cancel() { writer.cancel(); }
        };
    }

    /** The style to write {@code chatId}'s draft with: updated first if there's something new. Blocking. */
    public String learn(String chatId, List<Message> chat) {
        synchronized (LEARNING) {
            List<Message> mine = mine(chat);
            String newest = mine.isEmpty() ? null : mine.get(mine.size() - 1).id();
            List<StyleCorrection> corrections = store.pending();
            boolean fresh = newest != null && !newest.equals(store.learnedUpTo(chatId));
            String current = store.text();
            if (corrections.isEmpty() && !fresh) return current;
            try {
                String answer = program.write(StylePrompt.learn(current, mine.stream().map(Message::body).toList(), corrections,
                        app.unichat.support.I18n.locale()));
                if (answer == null) return current; // cancelled
                StylePrompt.Verdict v = StylePrompt.check(answer);
                if (v.problem() == StylePrompt.Problem.TOO_LONG) {
                    // Only too long: what it learned is there, so it's shortened once rather than thrown away.
                    String shorter = program.write(StylePrompt.shorten(answer));
                    if (shorter == null) return current; // cancelled
                    v = StylePrompt.check(shorter);
                }
                String file = v.file();
                if (file == null) {
                    System.err.println("Writing style not learned: " + v.problem());
                    return current;
                }
                synchronized (store) { // the commit and, when it was refused, the text it lost to, read as one
                    if (!store.commit(current, file, corrections.size(), chatId, newest)) return store.text();
                }
                System.out.println(learned(StyleDiff.between(current, file), corrections.size(), mine.size()));
                return file;
            } catch (AiFailure e) {
                System.err.println("Writing style not learned: the AI program failed");
                return current;
            }
        }
    }

    /** The log's line for a learning: counts only, never a trait (the log goes into error reports). */
    static String learned(StyleDiff changes, int corrections, int messages) {
        return "Writing style learned: " + count(changes.added().size(), "trait") + " added, " + changes.removed().size()
                + " changed/removed, from " + count(corrections, "correction") + " and " + count(messages, "message");
    }

    private static String count(int n, String noun) {
        return n + " " + noun + (n == 1 ? "" : "s");
    }

    /** My last text messages of the chat, oldest first. */
    private List<Message> mine(List<Message> chat) {
        List<Message> out = new ArrayList<>();
        for (int i = chat.size() - 1; i >= 0 && out.size() < MY_MESSAGES; i--) {
            Message m = chat.get(i);
            if (m.outgoing() && m.type() == MessageType.TEXT && !m.deleted() && m.body() != null && !m.body().isBlank()
                    && !store.isWrittenByAi(m.body())) out.add(0, m);
        }
        return out;
    }
}
