package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.service.ChatService;
import app.unichat.service.Toasts;
import app.unichat.support.I18n;
import app.unichat.support.Later;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * One window's message box: what it replies to or edits, and the typing it told. Its rules were the Java window's
 * {@code Composer}'s; every window now asks them here.
 */
final class Box implements MessageBox {
    /** How long typing is said after the last change. */
    static final long TYPING_MS = 4000;

    private final ChatService svc;
    private final String window;
    private final Later later;
    private final Toasts toasts;
    private final java.util.function.Supplier<Sending> sending;
    private final VoiceNoting voice;
    private volatile @Nullable Runnable listener;
    /** The window's AI around this box, told what's typed, sent and shown; none until {@link #useAi}. */
    private volatile @Nullable AiWriting ai;
    /** The chat the window shows (null: none). */
    private volatile @Nullable String shown;

    /** The chat the mode is about, the mode, and the message it replies to or edits. Guarded by this. */
    private @Nullable String modeChat;
    private Mode mode = Mode.NONE;
    private @Nullable Message target;
    /** Where typing was told, and what ends it. Guarded by this. */
    private @Nullable String typingIn;
    private Runnable typingEnds = () -> { };

    Box(ChatService svc, String window, Later later, Toasts toasts, java.util.function.Supplier<Sending> sending,
        java.util.concurrent.Executor work) {
        this.svc = svc;
        this.window = window;
        this.later = later;
        this.toasts = toasts;
        this.sending = sending;
        this.voice = new VoiceNoting(svc, work, later, this::say, this::changed, sending, this::answering);
    }

    void useAi(AiWriting writing) {
        ai = writing;
    }

    /** The window's AI around this box. */
    AiWriting ai() {
        return java.util.Objects.requireNonNull(ai, "made with its AI (Composing.made)");
    }

    /** The chat the window shows now (null: none). */
    @Nullable String shown() { return shown; }

    /** The message {@code chatId}'s box replies to now, or null. */
    synchronized @Nullable Message replyTarget(String chatId) {
        return chatId.equals(modeChat) && mode == Mode.REPLY ? target : null;
    }

    /** The message of mine {@code chatId}'s box edits now, or null. */
    synchronized @Nullable Message editTarget(String chatId) {
        return chatId.equals(modeChat) && mode == Mode.EDIT ? target : null;
    }

    /**
     * Runs {@code r} only while {@code chatId}'s box edits {@code messageId}, holding the box: an Esc or ↑ onto another
     * message waits until it's done, so what {@code r} tells the window comes before the mode's end. {@code r} must
     * only hand over (a listener that queues), never call back into the box.
     */
    synchronized boolean whileEditing(String chatId, String messageId, Runnable r) {
        Message m = editTarget(chatId);
        if (m == null || !m.id().equals(messageId)) return false;
        r.run();
        return true;
    }

    /** {@code text} as this window's toast. */
    private void say(String text) {
        toasts.tell(window, text);
    }

    /** Whether {@code m} is on the server: not still going out, nor failed (only deleted then). */
    static boolean onServer(Message m) {
        return m.status() != MessageStatus.SENDING && m.status() != MessageStatus.FAILED;
    }

    @Override
    public synchronized BoxView view(@Nullable String chatId) {
        Mode now = chatId != null && chatId.equals(modeChat) ? mode : Mode.NONE;
        Message m = target;
        String title = "";
        String text = "";
        if (now != Mode.NONE && m != null) {
            title = now == Mode.EDIT ? I18n.t("composer.editing")
                    : m.outgoing() ? I18n.t("composer.replyingSelf") : I18n.t("composer.replying", m.senderName());
            text = m.preview();
        }
        Chat c = chatId == null ? null : svc.chat(chatId);
        boolean mic = c != null && c.features().voiceSend() != null && now != Mode.EDIT;
        String placeholder = I18n.t(Core.ai().enabled() ? "composer.placeholderAi" : "composer.placeholder");
        List<Status> statuses = voice.preparing() ? List.of(new Status(VoiceNoting.PREPARING, I18n.t("composer.voicePreparing")))
                : List.of();
        return new BoxView(chatId, now, title, text, placeholder, I18n.t("composer.placeholder"), I18n.t("composer.help"), mic,
                chatId == null ? List.of() : Attaching.ways(), BoxFormats.of(c == null ? null : c.features()),
                voice.recordingIn(chatId), statuses);
    }

    @Override
    public void typed(String chatId, String text) {
        AiWriting a = ai;
        if (a != null) a.typed(chatId, text);
        boolean tell;
        String stopIn;
        synchronized (this) {
            if (editing(chatId) || !Core.preferences().sendTypingNotifications()) return;
            if (text.isEmpty()) {
                stopIn = endTyping();
                tell = false;
            } else {
                stopIn = typingIn != null && !typingIn.equals(chatId) ? endTyping() : null;
                tell = typingIn == null;
                typingIn = chatId;
                typingEnds.run();
                typingEnds = later.after(TYPING_MS, () -> stopTyping(chatId));
            }
        }
        if (stopIn != null) svc.sendTyping(stopIn, false);
        if (tell) svc.sendTyping(chatId, true);
    }

    @Override
    public void stopTyping(String chatId) {
        String stopIn;
        synchronized (this) {
            if (!chatId.equals(typingIn)) return;
            stopIn = endTyping();
        }
        if (stopIn != null) svc.sendTyping(stopIn, false);
    }

    /** The chat typing was told in, now ended (null: none); guarded by this. */
    private @Nullable String endTyping() {
        typingEnds.run();
        typingEnds = () -> { };
        String was = typingIn;
        typingIn = null;
        return was;
    }

    @Override
    public void opened(@Nullable String chatId) {
        placed(chatId);
    }

    @Override
    public CompletableFuture<Void> record(String chatId) {
        return voice.record(chatId);
    }

    @Override
    public Voice voice() {
        return voice.voice();
    }

    @Override
    public void sendVoice(String chatId) {
        voice.send(chatId); // the note of the chat it was told, never another's
    }

    /** What something sent to {@code chatId} now answers; the box leaves its mode in the same step, as a sent text does. */
    private @Nullable String answering(String chatId) {
        String id;
        synchronized (this) {
            if (!chatId.equals(modeChat)) return null;
            id = mode == Mode.REPLY && target != null ? target.id() : null;
            leaveMode();
        }
        changed();
        return id;
    }

    @Override
    public void discardVoice() {
        voice.discard(null);
    }

    /** The window opened {@code chatId}: typing told elsewhere stops, a mode of another chat is left, a recording discarded. */
    void placed(@Nullable String chatId) {
        boolean moved = !java.util.Objects.equals(shown, chatId);
        shown = chatId;
        voice.opened(chatId);
        AiWriting a = ai;
        if (a != null && moved) a.opened(chatId);
        String stopIn = null;
        boolean left = false;
        synchronized (this) {
            if (typingIn != null && !typingIn.equals(chatId)) stopIn = endTyping();
            if (modeChat != null && !modeChat.equals(chatId)) {
                leaveMode();
                left = true;
            }
        }
        if (stopIn != null) svc.sendTyping(stopIn, false);
        if (left) changed();
    }

    /** The window went: what it typed stops, and what it recorded goes. */
    void gone() {
        voice.discard(null);
        AiWriting a = ai;
        if (a != null) a.gone();
        String stopIn;
        synchronized (this) {
            stopIn = endTyping();
        }
        if (stopIn != null) svc.sendTyping(stopIn, false);
    }

    @Override
    public CompletableFuture<Void> send(String chatId, String text) {
        String said = text.strip();
        if (said.isEmpty()) return CompletableFuture.completedFuture(null);
        Mode was;
        Message m;
        synchronized (this) {
            boolean here = chatId.equals(modeChat);
            was = here ? mode : Mode.NONE;
            m = here ? target : null;
            if (here) leaveMode();
        }
        stopTyping(chatId);
        AiWriting a = ai;
        if (a != null && was != Mode.EDIT) a.sent(chatId, said); // a draft changed before it went teaches the style
        CompletableFuture<Void> sent = was == Mode.EDIT && m != null
                ? svc.editMessage(chatId, m.id(), said) // always: the same text confirmed makes the network write it as written
                : sending.get().send(chatId, said, was == Mode.REPLY && m != null ? m.id() : null);
        if (was != Mode.NONE) changed();
        return sent.exceptionally(this::failed);
    }

    private @Nullable Void failed(Throwable t) {
        say(I18n.t("composer.sendFailed", FileFailures.said(t)));
        return null;
    }

    @Override
    public CompletableFuture<Void> attach(String chatId, String wayId, List<java.nio.file.Path> files) {
        String reply = answering(chatId);
        return Attaching.send(svc, sending.get(), chatId, wayId, files, reply, this::failed);
    }

    @Override
    public String paste(boolean files, boolean text, boolean image) {
        return Attaching.paste(files, text, image);
    }

    @Override
    public CompletableFuture<Void> pasteImage(String chatId, byte[] png) {
        java.nio.file.Path file;
        try {
            file = Attaching.pasted(png);
        } catch (java.io.IOException e) {
            failed(e);
            return CompletableFuture.completedFuture(null);
        }
        return attach(chatId, Attaching.photo(), List.of(file));
    }

    @Override
    public FormatEdit format(String chatId, String formatId, String text, int from, int to) {
        Chat c = svc.chat(chatId);
        return BoxFormats.apply(c == null ? null : c.features(), formatId, text, from, to);
    }

    @Override
    public ProtectSheet protectSheet() {
        return Protecting.sheet();
    }

    @Override
    public CompletableFuture<Void> protect(String chatId, String levelId, java.nio.file.Path picture) {
        return Protecting.protect(svc, chatId, levelId, picture).exceptionally(err -> {
            toasts.tell(window, FileFailures.said(err));
            return null;
        });
    }

    @Override
    public void reply(String chatId, String messageId) {
        Message m = find(chatId, messageId);
        if (m == null) return;
        enter(chatId, Mode.REPLY, m);
    }

    @Override
    public String edit(String chatId, String messageId) {
        Message m = find(chatId, messageId);
        if (m == null || !m.outgoing() || m.deleted() || !editable(chatId, m)) return "";
        enter(chatId, Mode.EDIT, m);
        return m.body();
    }

    @Override
    public @Nullable String editLast(String chatId) {
        List<Message> all = svc.messages(chatId);
        for (int i = all.size() - 1; i >= 0; i--) {
            Message m = all.get(i);
            if (m.outgoing() && !m.deleted() && !m.isMedia()) {
                // Still going, waiting to go again, or past the time its network lets it be edited: what the menu offers.
                if (!editable(chatId, m)) return null;
                enter(chatId, Mode.EDIT, m);
                return m.body();
            }
        }
        return null;
    }

    /** Whether {@code m} may be edited now, as its message's menu says (on the server, within its network's time). */
    private boolean editable(String chatId, Message m) {
        Chat c = svc.chat(chatId);
        return c != null && app.unichat.service.MessageActions.editable(m, c.features(), java.time.Instant.now());
    }

    @Override
    public boolean cancelMode(String chatId) {
        boolean wasEdit;
        synchronized (this) {
            if (!chatId.equals(modeChat)) return false;
            wasEdit = mode == Mode.EDIT;
            leaveMode();
        }
        changed();
        return wasEdit;
    }

    @Override
    public @Nullable String takeReply(String chatId) {
        String id;
        synchronized (this) {
            if (!chatId.equals(modeChat) || mode != Mode.REPLY || target == null) return null;
            id = target.id();
            leaveMode();
        }
        changed();
        return id;
    }

    /** Whether {@code chatId}'s box edits a message now. */
    synchronized boolean editing(String chatId) {
        return chatId.equals(modeChat) && mode == Mode.EDIT;
    }

    @Override
    public void onChanged(@Nullable Runnable l) { listener = l; }

    private void enter(String chatId, Mode m, Message about) {
        String stopIn = null;
        synchronized (this) {
            modeChat = chatId;
            mode = m;
            target = about;
            if (m == Mode.EDIT && chatId.equals(typingIn)) stopIn = endTyping(); // an edit isn't typing a message
        }
        if (stopIn != null) svc.sendTyping(stopIn, false);
        changed();
    }

    /** Guarded by this. */
    private void leaveMode() {
        modeChat = null;
        mode = Mode.NONE;
        target = null;
    }

    private @Nullable Message find(String chatId, String messageId) {
        for (Message m : svc.messages(chatId)) if (m.id().equals(messageId)) return m;
        return null;
    }

    void changed() {
        Runnable l = listener;
        if (l != null) l.run();
    }
}
