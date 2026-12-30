package app.unichat.service.compose;

import app.unichat.api.AiFailure;
import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.Writing;
import app.unichat.model.Message;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.KeyNames;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The AI around one window's box as the core runs it: drafts, corrections, where a late answer goes, cancelling. */
class AiWritingTest {
    private final ScriptedChatService svc = new ScriptedChatService();
    private final WindowStates states = WindowStates.inMemory();
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.systemUTC(), Runnable::run);
    private final MessageBox box = views.composing().box("w");
    private final Writing writing = views.composing().writing("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private final List<Writing.BoxText> put = new CopyOnWriteArrayList<>();
    private final List<String> prompts = new CopyOnWriteArrayList<>();
    private boolean wasOn;
    private String chat;
    private String other;

    @BeforeEach
    void setUp() {
        wasOn = Core.ai().enabled();
        Core.ai().setEnabled(true);
        views.bars("w").onToast(t -> toasts.add(t.text()));
        writing.onText(put::add);
        chat = svc.chats().get(0).id();
        other = svc.chats().get(1).id();
        box.opened(chat);
    }

    @AfterEach
    void stop() {
        Core.ai().setEnabled(wasOn);
        WindowViews.forget(svc);
        svc.stop();
    }

    private void writers(AiWriter w) {
        views.composing().useReplyWriter(() -> w);
        views.composing().useFixWriter(() -> w);
    }

    private AiWriter answering(String answer) {
        return p -> {
            prompts.add(p);
            return answer;
        };
    }

    @Test
    void aDraftFromAnotherComputerLandsInTheBoxShowingItsChatUnlessSomethingWasTypedThere() {
        states.adoptDrafts(java.util.Map.of(chat, "escrito en el portátil"));
        assertEquals(List.of(new Writing.BoxText(chat, "escrito en el portátil", 22, 22)), put, "the box showing it has it at once");
        box.typed(chat, "escrito en el portátil, y aquí más");
        states.adoptDrafts(java.util.Map.of(chat, "otra vez allá"));
        assertEquals(1, put.size(), "never over what was typed here since");
        states.adoptDrafts(java.util.Map.of(other, "para el otro"));
        assertEquals(1, put.size(), "a chat not shown reads it when opened");
        assertEquals("para el otro", states.of("w").draft(other));
    }

    @Test
    void aDraftLandsInTheBoxOfTheChatShownWithItsUndoSaid() {
        writers(answering("Claro, el sábado"));
        writing.pressAi(chat, AiLooks.REPLY.id(), "sí pero el sábado");
        assertEquals(List.of(new Writing.BoxText(chat, "Claro, el sábado", 16, 16)), put);
        assertEquals(List.of(I18n.t("composer.draftReady", KeyNames.key("Z"))), toasts);
        assertTrue(prompts.getFirst().contains("sí pero el sábado"), "what was written is the draft's idea");
    }

    @Test
    void aDraftForAChatLeftGoesToItsDraftAndSaysSo() {
        AiWriter late = new AiWriter() {
            @Override public @Nullable String write(String prompt) {
                box.opened(other); // the person moved on while it wrote
                return "Para el otro";
            }
        };
        writers(late);
        writing.pressAi(chat, AiLooks.REPLY.id(), "");
        assertTrue(put.isEmpty(), "never into another chat's box");
        assertEquals("Para el otro", states.of("w").draft(chat));
        assertEquals(List.of(I18n.t("composer.draftElsewhere")), toasts);
    }

    @Test
    void aCorrectionReplacesOnlyWhatWasStillWritten() {
        writers(answering("Hola, ¿cómo estás?"));
        box.typed(chat, "hola como estas");
        writing.pressAi(chat, AiLooks.FIX.id(), "hola como estas");
        assertEquals("Hola, ¿cómo estás?", put.getFirst().text());
        assertEquals(I18n.t("composer.fixed", KeyNames.key("Z")), toasts.getFirst());

        put.clear();
        toasts.clear();
        writers(p -> {
            box.typed(chat, "hola como estas y"); // kept writing meanwhile
            return "Hola, ¿cómo estás?";
        });
        writing.pressAi(chat, AiLooks.FIX.id(), "hola como estas");
        assertTrue(put.isEmpty());
        assertEquals(List.of(I18n.t("composer.fixChanged")), toasts);
    }

    @Test
    void aCorrectionForAChatLeftGoesToItsDraftOnlyIfItsStillWhatWasSent() {
        states.of("w").setDraft(chat, "hola como estas");
        writers(p -> {
            box.opened(other); // moved on while it corrected; the draft left there is what it corrected
            return "Hola, ¿cómo estás?";
        });
        writing.pressAi(chat, AiLooks.FIX.id(), "hola como estas");
        assertTrue(put.isEmpty(), "never into another chat's box");
        assertEquals("Hola, ¿cómo estás?", states.of("w").draft(chat));
        assertEquals(List.of(I18n.t("composer.fixedElsewhere")), toasts);

        toasts.clear();
        box.opened(chat);
        states.of("w").setDraft(chat, "otra cosa");
        writers(p -> {
            box.opened(other);
            states.of("w").setDraft(chat, "otra cosa y más"); // its draft changed meanwhile: it stays
            return "Otra cosa.";
        });
        writing.pressAi(chat, AiLooks.FIX.id(), "otra cosa");
        assertEquals("otra cosa y más", states.of("w").draft(chat));
        assertTrue(toasts.isEmpty(), toasts.toString());
    }

    /**
     * The window left the chat before the core heard it (its moves queue behind it): the core offered the correction to
     * the box, the window turned it down, and it goes to that chat's draft as the core hears the move, never lost (CI's
     * AiReplyUiTest.aCorrectionFollowsItsChat found "ola" there now and then).
     */
    @Test
    void aCorrectionTheWindowTurnsDownHavingMovedGoesToItsChatsDraft() {
        states.of("w").setDraft(chat, "ola");
        writing.onText(t -> {
            put.add(t);
            assertFalse(writing.applying(t, other), "the window shows the other chat already");
        });
        writers(answering("Hola"));
        writing.pressAi(chat, AiLooks.FIX.id(), "ola");
        assertEquals(1, put.size(), "offered: the core hadn't heard the move");
        box.opened(other); // the move, heard after
        assertEquals("Hola", states.of("w").draft(chat));
        assertEquals(I18n.t("composer.fixedElsewhere"), toasts.getLast());
    }

    /** Turned down, and the window goes before the core heard it move: the correction still goes to the chat's draft. */
    @Test
    void aCorrectionTurnedDownGoesToItsDraftWhenTheWindowGoes() {
        states.of("w").setDraft(chat, "ola");
        writing.onText(t -> assertFalse(writing.applying(t, other)));
        writers(answering("Hola"));
        writing.pressAi(chat, AiLooks.FIX.id(), "ola");
        assertEquals("ola", states.of("w").draft(chat), "waits for where the window went");
        views.composing().gone("w");
        assertEquals("Hola", states.of("w").draft(chat));
    }

    /** The same once the core has heard the move by the time the window turns it down, and for a draft. */
    @Test
    void aDraftTheWindowTurnsDownGoesToItsChatsDraftAtOnceIfTheMoveWasHeard() {
        writing.onText(t -> {
            put.add(t);
            box.opened(other); // heard before the window answers
            assertFalse(writing.applying(t, other));
        });
        writers(answering("Para el otro"));
        writing.pressAi(chat, AiLooks.REPLY.id(), "");
        assertEquals(1, put.size());
        assertEquals("Para el otro", states.of("w").draft(chat));
        assertEquals(List.of(I18n.t("composer.draftElsewhere")), toasts, "never \"ready\" for a draft that isn't there");
    }

    @Test
    void nothingToCorrectOrNothingChangedIsSaid() {
        writers(answering("Ya está bien."));
        writing.pressAi(chat, AiLooks.FIX.id(), "   ");
        assertEquals(List.of(AiLooks.FIX.nothing()), toasts);
        toasts.clear();
        writing.pressAi(chat, AiLooks.FIX.id(), "Ya está bien.");
        assertEquals(List.of(I18n.t("composer.fixNothing")), toasts);
        assertTrue(put.isEmpty());
    }

    @Test
    void pressingAgainWhileItWritesCancelsIt() throws Exception {
        AtomicInteger cancelled = new AtomicInteger();
        List<Thread> writers = new CopyOnWriteArrayList<>();
        java.util.concurrent.CompletableFuture<@Nullable String> answer = new java.util.concurrent.CompletableFuture<>();
        ScriptedChatService elsewhere = new ScriptedChatService();
        WindowViews slow = WindowViews.start(elsewhere, WindowStates.inMemory(), new ManualLater(), Clock.systemUTC(),
                r -> writers.add(Thread.ofVirtual().start(r))); // the writer waits on a thread of its own
        Writing w = slow.composing().writing("w");
        slow.composing().useReplyWriter(() -> new AiWriter() {
            @Override public @Nullable String write(String prompt) {
                try {
                    return answer.get();
                } catch (java.util.concurrent.ExecutionException e) {
                    return null;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return null;
                }
            }

            @Override public void cancel() {
                cancelled.incrementAndGet();
                answer.complete(null);
            }
        });
        String c = elsewhere.chats().get(0).id();
        w.pressAi(c, AiLooks.REPLY.id(), "");
        Writing.AiButton busy = w.view(c).ai().getFirst();
        assertTrue(busy.busy());
        assertEquals(AiLooks.REPLY.cancel(), busy.label());
        assertEquals(1, w.view(c).working().size(), "its line under the box");
        w.pressAi(c, AiLooks.REPLY.id(), "");
        assertEquals(1, cancelled.get());
        for (Thread t : writers) t.join(); // lesson-ok: test-future-join, a Thread's: what it cancelled ends before the session
        WindowViews.forget(elsewhere);
        elsewhere.stop();
    }

    /**
     * Drawing the box asked which program writes every time, which found a program not installed by asking a login
     * shell: on CI's Linux, hundreds a second on the FX thread. Asked only while something is being written.
     */
    @Test
    void drawingTheBoxWhileNothingIsWrittenNeverAsksWhichProgram() {
        app.unichat.api.AiPreferences real = Core.ai();
        AtomicInteger asked = new AtomicInteger();
        Core.use((app.unichat.api.AiPreferences) java.lang.reflect.Proxy.newProxyInstance(app.unichat.api.AiPreferences.class.getClassLoader(), // NOPMD: UseProperClassLoader, made where its interface was loaded
                new Class<?>[] {app.unichat.api.AiPreferences.class}, (proxy, m, args) -> {
                    if (m.getName().equals("program")) asked.incrementAndGet();
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        try {
            for (int i = 0; i < 3; i++) assertTrue(writing.view(chat).working().isEmpty());
            assertEquals(0, asked.get(), "nothing is being written: no program to name");
        } finally {
            Core.use(real);
        }
    }

    @Test
    void aFailureIsSaidAndTheButtonIsFreeAgain() {
        writers(p -> { throw new AiFailure("Not logged in"); });
        writing.pressAi(chat, AiLooks.REPLY.id(), "");
        assertEquals(List.of("Not logged in"), toasts);
        assertTrue(writing.view(chat).ai().stream().noneMatch(Writing.AiButton::busy));
        assertTrue(writing.view(chat).working().isEmpty());
    }

    @Test
    void replyingWithAiAnswersThatMessage() {
        Message theirs = svc.messages(chat).stream().filter(m -> !m.outgoing()).findFirst().orElseThrow();
        writers(answering("Sí"));
        writing.replyWithAi(chat, theirs.id(), "");
        assertEquals(MessageBox.Mode.REPLY, box.view(chat).mode());
        assertTrue(prompts.getFirst().contains("chose to reply to this message"), prompts.getFirst());
    }

    @Test
    void withTheAiOffThereAreNoButtonsAndNothingStarts() {
        Core.ai().setEnabled(false);
        writers(answering("no"));
        assertTrue(writing.view(chat).ai().isEmpty());
        writing.pressAi(chat, AiLooks.REPLY.id(), "x");
        assertTrue(put.isEmpty() && prompts.isEmpty());
    }
}
