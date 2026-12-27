package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.FixMode;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.service.Savings;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * What happens to a text sent from a box before it goes, and the order a chat's sends keep: with the AI on and fixing
 * chosen, before (it waits in its chat's {@link SendQueue}, corrected) or after (it goes, and {@link SentFixes} corrects
 * it once the server has it). A command ("!wa sync" to a bridge, "/…") goes as typed: an AI's version of it would run
 * unseen. The session's, for every window.
 */
final class Sending {
    private final ChatService svc;
    private final SendQueue queue;
    private final SentFixes fixes;

    /** {@code tell}: what the queue and the corrections say, in the person's words. */
    Sending(ChatService svc, Consumer<String> tell) {
        this.svc = svc;
        this.queue = SendQueue.of(svc);
        queue.tellTo(tell);
        // What was written stays as a version (asked when used: AutoSave runs threads of its own).
        queue.onCorrected((chatId, sent, written) -> Savings.of(svc).wroteBefore(chatId, sent, written));
        this.fixes = new SentFixes(svc, tell);
        svc.addListener(fixes);
    }

    /** Whether {@code text} goes as typed, never corrected by itself (a bridge's command, a slash command). */
    static boolean command(String text) {
        String said = Message.withoutEmoteCommand(text);
        return said.startsWith("!") || said.startsWith("/");
    }

    /** How {@code text} is corrected by itself as it's sent, if at all. */
    static FixMode mode(String text) {
        return Core.ai().enabled() && !command(text) ? Core.ai().fixMode() : FixMode.OFF;
    }

    /**
     * Sends {@code text} written in {@code chatId}, answering {@code replyId}: queued to be corrected first, or sent now
     * (and expected, to be corrected after). Done once the service has it, or once it's queued.
     */
    java.util.concurrent.CompletableFuture<Void> send(String chatId, String text, @Nullable String replyId) {
        FixMode m = mode(text);
        if (m == FixMode.BEFORE) {
            queue.submit(chatId, text, replyId);
            return java.util.concurrent.CompletableFuture.completedFuture(null);
        }
        if (m == FixMode.AFTER) fixes.expect(chatId, Message.withoutEmoteCommand(text)); // told before it goes: the server may confirm it first
        return svc.sendText(chatId, text, replyId);
    }

    /** Sends with {@code send} in {@code chatId}'s turn: behind the texts waiting there to be corrected. */
    void inTurn(String chatId, Runnable send) {
        queue.inOrder(chatId, send);
    }

    SendQueue queue() { return queue; }

    SentFixes fixes() { return fixes; }

    /** The session ended: corrections after sending hear nothing more. */
    void stop() {
        svc.removeListener(fixes);
    }
}
