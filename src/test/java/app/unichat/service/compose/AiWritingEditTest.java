package app.unichat.service.compose;

import app.unichat.api.Assistant;
import app.unichat.api.Core;
import app.unichat.api.DraftTracker;
import app.unichat.api.MessageBox;
import app.unichat.api.StyleCorrection;
import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.model.MessageStatus;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ⌘I while the box edits a message of mine: the core asks for that message rewritten, never for a reply. */
class AiWritingEditTest {
    private final Assistant real = Core.assistant();
    /** What the core asked the assistant, by method; learning does nothing here. */
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private final Assistant was = install();
    private final ScriptedChatService svc = new ScriptedChatService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.systemUTC(), Runnable::run);
    private final MessageBox box = views.composing().box("w");
    private final Writing writing = views.composing().writing("w");
    private final List<Writing.BoxText> put = new CopyOnWriteArrayList<>();
    private final List<String> prompts = new CopyOnWriteArrayList<>();
    private boolean wasOn;
    private String chat;

    private Assistant install() {
        Assistant before = Core.assistant();
        Core.use((Assistant) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Assistant.class},
                (proxy, m, args) -> {
                    asked.add(m.getName());
                    if (m.getName().equals("learn")) return null;
                    if (m.getName().equals("drafts")) return tracker(real.drafts());
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        return before;
    }

    private DraftTracker tracker(DraftTracker d) {
        return new DraftTracker() {
            @Override public void drafted(String chatId, String draft) {
                asked.add("drafted");
                d.drafted(chatId, draft);
            }

            @Override public void forget(@Nullable String chatId) { d.forget(chatId); }

            @Override public @Nullable StyleCorrection corrected(String chatId,
                    @Nullable String text, List<Message> messages) {
                return d.corrected(chatId, text, messages);
            }
        };
    }

    @BeforeEach
    void setUp() {
        wasOn = Core.ai().enabled();
        Core.ai().setEnabled(true);
        writing.onText(put::add);
        chat = svc.chats().get(0).id();
        box.opened(chat);
        views.composing().useReplyWriter(() -> p -> {
            prompts.add(p);
            return "Sí, voy de nuevo a las 5";
        });
    }

    @AfterEach
    void stop() {
        Core.ai().setEnabled(wasOn);
        Core.use(was);
        WindowViews.forget(svc);
        svc.stop();
    }

    private Message mine(String text) throws InterruptedException, java.util.concurrent.ExecutionException {
        svc.sendText(chat, text, null).get();
        Message m = svc.messages(chat).getLast();
        svc.rewrite(chat, m.id(), x -> x.setStatus(MessageStatus.SENT)); // on the server: it can be edited
        return svc.messages(chat).getLast();
    }

    @Test
    void aDraftWhileEditingRewritesThatMessageAndIsNoReply() throws Exception {
        Message m = mine("si voy denuevo a las 5");
        assertEquals("si voy denuevo a las 5", box.edit(chat, m.id()));
        writing.pressAi(chat, AiLooks.REPLY.id(), "si voy denuevo a las 5");
        String p = prompts.getFirst();
        assertTrue(p.startsWith("Rewrite a message this person (\"Me\") already sent"), p);
        assertTrue(p.contains("What it said when sent:\nsi voy denuevo a las 5"), p);
        assertFalse(p.contains("Draft the message"), p);
        assertEquals("Sí, voy de nuevo a las 5", put.getFirst().text());
        assertEquals(MessageBox.Mode.EDIT, box.view(chat).mode(), "still an edit of that message");
        assertFalse(asked.contains("drafted"), "a rewrite isn't a reply's draft: an edit sent never teaches as one: " + asked);
    }

    @Test
    void outOfTheEditItIsAReplyAgain() throws Exception {
        Message m = mine("si voy");
        box.edit(chat, m.id());
        box.cancelMode(chat);
        writing.pressAi(chat, AiLooks.REPLY.id(), "");
        assertTrue(prompts.getFirst().startsWith("Draft the message"), prompts.getFirst());
        assertTrue(asked.contains("drafted"), asked.toString());
    }

    /** A rewrite that comes back once the edit is over never lands: it would go out as a new message or over another. */
    @Test
    void aRewriteForAnEditThatEndedIsDropped() throws Exception {
        Message x = mine("si voy denuevo");
        Message y = mine("otro mensaje");
        List<String> toasts = new CopyOnWriteArrayList<>();
        views.bars("w").onToast(t -> toasts.add(t.text()));
        for (Runnable meanwhile : List.<Runnable>of(() -> box.cancelMode(chat), () -> box.edit(chat, y.id()),
                () -> box.opened(svc.chats().get(1).id()))) {
            box.opened(chat);
            box.edit(chat, x.id());
            views.composing().useReplyWriter(() -> p -> {
                meanwhile.run();
                return "Sí, voy de nuevo";
            });
            writing.pressAi(chat, AiLooks.REPLY.id(), "si voy denuevo");
        }
        assertTrue(put.isEmpty(), "never into the box: " + put);
        assertEquals("", states.of("w").draft(chat), "nor the chat's draft");
        assertEquals(java.util.Collections.nCopies(3, app.unichat.support.I18n.t("composer.rewriteGone")), toasts);
    }

    /** A rewrite never searches the web, nor waits for voice notes picked for a reply, brackets or not. */
    @Test
    void aRewriteNeverSearchesNorHearsVoiceNotes() throws Exception {
        boolean hearing = Core.ai().hearVoiceNotes();
        Core.ai().setHearVoiceNotes(true);
        try {
            List<String> how = new CopyOnWriteArrayList<>();
            views.composing().useReplyWriter(() -> new AiWriter() {
                @Override public String write(String p) {
                    how.add("plain");
                    return "ok";
                }

                @Override public AiWriter searching() {
                    how.add("searching");
                    return this;
                }
            });
            Message m = mine("nos vemos en [lugar]");
            box.edit(chat, m.id());
            asked.clear();
            writing.pressAi(chat, AiLooks.REPLY.id(), "nos vemos en [lugar]");
            assertEquals(List.of("plain"), how);
            assertFalse(asked.contains("voiceNotesToHear"), asked.toString());
        } finally {
            Core.ai().setHearVoiceNotes(hearing);
        }
    }

    /**
     * What the core hands over says which message it rewrites, and whether it still fits is the core's to say when the
     * window applies it: a window whose Esc reached the core after the rewrite left it drops it (review: over the wire
     * the event and the Esc's answer travel apart, and it landed in a plain box to go out as new).
     */
    @Test
    void aRewriteFitsOnlyWhileThatMessageIsEdited() throws Exception {
        Message m = mine("si voy denuevo");
        Message other = mine("otro");
        box.edit(chat, m.id());
        writing.pressAi(chat, AiLooks.REPLY.id(), "si voy denuevo");
        Writing.BoxText t = put.getFirst();
        assertEquals(m.id(), t.rewrites());
        List<String> toasts = new CopyOnWriteArrayList<>();
        views.bars("w").onToast(x -> toasts.add(x.text()));
        assertTrue(writing.applying(t, chat));
        box.edit(chat, other.id());
        assertFalse(writing.applying(t, chat), "another message edited");
        box.cancelMode(chat);
        assertFalse(writing.applying(t, chat), "the edit ended");
        assertEquals(List.of(app.unichat.support.I18n.t("composer.draftReady", app.unichat.support.KeyNames.key("Z")),
                app.unichat.support.I18n.t("composer.rewriteGone"), app.unichat.support.I18n.t("composer.rewriteGone")), toasts,
                "ready said once the window has it, too late said when it doesn't");
        assertTrue(writing.applying(new Writing.BoxText(chat, "un borrador", 0, 0), chat), "a draft or a fix always fits");
        assertFalse(writing.applying(new Writing.BoxText(chat, "un borrador", 0, 0), "otro"), "in the chat it's for");
        assertEquals(3, toasts.size(), "and says nothing: its own toast came with it");
        box.edit(chat, m.id());
        assertFalse(writing.applying(t, svc.chats().get(1).id()), "the window shows another chat");
        assertEquals(app.unichat.support.I18n.t("composer.rewriteGone"), toasts.getLast(), "and said");
    }
}
