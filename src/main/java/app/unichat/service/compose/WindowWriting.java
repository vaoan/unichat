package app.unichat.service.compose;

import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.support.Lines;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/** One window's {@link Writing}: the session's queue and corrections after sending, as that window shows them. */
final class WindowWriting implements Writing {
    /** How much of a waiting text a row shows. */
    static final int PREVIEW = 60;

    private final ChatService svc;
    private final Supplier<Sending> sending;
    private final AiWriting ai;
    /** What the queue and the corrections tell, while this window listens. Guarded by this. */
    private @Nullable Runnable heard;

    WindowWriting(ChatService svc, Supplier<Sending> sending, AiWriting ai) {
        this.svc = svc;
        this.sending = sending;
        this.ai = ai;
    }

    /** The AI around the box it was made with. */
    AiWriting ai() {
        return ai;
    }

    @Override
    public WritingView view(@Nullable String chatId) {
        if (chatId == null) return new WritingView(List.of(), List.of(), ai.buttons(), ai.working());
        Sending s = sending.get();
        List<Queued> queued = new ArrayList<>();
        for (SendQueue.Pending p : s.queue().waiting(chatId)) {
            String preview = Lines.cut(p.text(), PREVIEW);
            String would = p.wouldAnswer();
            queued.add(new Queued(p.n(), I18n.t("sendQueue.waiting", preview.replace('\n', ' ')),
                    would == null ? "" : I18n.t("sendQueue.wouldAnswer", would),
                    I18n.t("sendQueue.sendNowFor", preview), I18n.t("sendQueue.cancelFor", preview)));
        }
        List<String> fixing = new ArrayList<>();
        for (Message m : svc.messages(chatId)) if (s.fixes().fixing(m.id())) fixing.add(m.id());
        return new WritingView(List.copyOf(queued), List.copyOf(fixing), ai.buttons(), ai.working());
    }

    @Override
    public void cancelQueued(String chatId, long n) {
        SendQueue.Pending p = pending(chatId, n);
        if (p != null) sending.get().queue().cancel(p);
    }

    @Override
    public void sendQueuedNow(String chatId, long n) {
        SendQueue.Pending p = pending(chatId, n);
        if (p != null) sending.get().queue().sendNow(p);
    }

    private SendQueue.@Nullable Pending pending(String chatId, long n) {
        for (SendQueue.Pending p : sending.get().queue().waiting(chatId)) if (p.n() == n) return p;
        return null;
    }

    @Override
    public CompletableFuture<Void> fixMessage(String chatId, String messageId) {
        for (Message m : svc.messages(chatId)) {
            if (m.id().equals(messageId) && m.outgoing() && !m.deleted()) return sending.get().fixes().fix(m);
        }
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public void pressAi(String chatId, String buttonId, String text) {
        ai.press(chatId, buttonId, text);
    }

    @Override
    public void replyWithAi(String chatId, String messageId, String text) {
        ai.replyWithAi(chatId, messageId, text);
    }

    @Override
    public void hearAhead(String chatId) {
        ai.opened(chatId);
    }

    @Override
    public boolean applying(BoxText t, @Nullable String shownChat) {
        return ai.applying(t, shownChat);
    }

    @Override
    public void onText(java.util.function.@Nullable Consumer<BoxText> listener) {
        ai.onText(listener);
    }

    @Override
    public synchronized void onChanged(@Nullable Runnable listener) {
        ai.onChanged(listener);
        Sending s = sending.get();
        Runnable was = heard;
        if (was != null) {
            s.queue().removeListener(was);
            s.fixes().removeListener(was);
        }
        heard = listener;
        if (listener != null) {
            s.queue().addListener(listener);
            s.fixes().addListener(listener);
        }
    }

    /** The window went: it hears nothing more. */
    void gone() {
        onChanged(null);
    }
}
