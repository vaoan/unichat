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
    private final WindowViews views = WindowViews.start(svc, WindowStates.inMemory(), new ManualLater(), Clock.systemUTC(), Runnable::run);
    private final MessageBox box = views.composing().box("w");
    private final Writing writing = views.composing().writing("w");
    private final List<Writing.BoxText> put = new CopyOnWriteArrayList<>();
    private final List<String> prompts = new CopyOnWriteArrayList<>();
    private boolean wasOn;
    private String chat;

    private Assistant install() {
        Assistant before = Core.assistant();
        Core.use((Assistant) java.lang.reflect.Proxy.newProxyInstance(Assistant.class.getClassLoader(), new Class<?>[] {Assistant.class},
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

    private Message mine(String text) throws Exception {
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
}
