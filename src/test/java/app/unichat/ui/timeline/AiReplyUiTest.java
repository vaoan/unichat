package app.unichat.ui.timeline;

import app.unichat.api.StyleCorrection;

import app.unichat.api.AiFailure;

import app.unichat.ui.FxWait;
import app.unichat.ui.KeptPlace;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class AiReplyUiTest {
    private static final String CHAT = "!family:demo";
    private MockChatService svc;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private Composer composer;
    @SuppressWarnings("NullAway.Init") // the @BeforeEach sets it
    private Stage stage;
    private final List<String> errors = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final List<String> prompts = new ArrayList<>();

    @BeforeAll
    static void toolkit() throws Exception {
        CompletableFuture<Void> up = new CompletableFuture<>();
        try {
            Platform.startup(() -> up.complete(null));
        } catch (IllegalStateException running) {
            up.complete(null);
        }
        up.get();
        Platform.setImplicitExit(false);
    }

    @BeforeEach
    void open() throws Exception {
        svc = new MockChatService();
        FxWait.onFx(() -> {
            AiButtons.show(true);
            composer = new Composer(svc, errors::add);
            composer.setChat(CHAT);
            stage = new Stage();
            stage.setScene(new Scene(composer, 700, 120));
            stage.show();
        });
    }

    /** The assistant before a test's writer took over learning, put back after. */
    private app.unichat.api.@Nullable Assistant was;

    @AfterEach
    void close() throws Exception {
        app.unichat.api.Assistant before = was;
        if (before != null) app.unichat.api.Core.use(before);
        was = null;
        FxWait.onFx(() -> {
            stage.close();
            AiButtons.show(false);
        });
    }

    private void writer(app.unichat.service.compose.AiWriter w) throws InterruptedException {
        FxWait.onFx(() -> app.unichat.service.WindowViews.ofItsOwn(svc).composing().useReplyWriter(() -> w));
        app.unichat.api.Assistant replaced = AiStandIn.learningWith(w); // learning runs in the core, with its own program
        if (was == null) was = replaced;
    }

    /** Clicked: the focus on the button, then fired, in one turn (never wherever the scene's first pulse put the focus). */
    private void press() throws InterruptedException {
        FxWait.onFx(() -> {
            button().requestFocus();
            button().fire();
        });
    }

    private Button button() { return (Button) composer.lookup(".ai-button"); }

    private String text() throws InterruptedException {
        return fx(() -> ((TextArea) composer.lookup(".text-area")).getText());
    }

    @Test
    void replyingWithAiToAnOlderMessageAnswersThatOneAndBuildsOnWhatWasWritten() throws Exception {
        app.unichat.model.Message older = svc.messages(CHAT).stream().filter(m -> !m.outgoing() && m.body() != null && !m.body().isBlank())
                .findFirst().orElseThrow();
        writer(p -> {
            prompts.add(p);
            return "Claro, el sábado sí";
        });
        write("sí pero el sábado");
        FxWait.onFx(() -> composer.replyWithAi(older));
        FxWait.until("the draft in the box", () -> text().equals("Claro, el sábado sí"));
        String draft = prompts.stream().filter(p -> p.startsWith("Draft the message")).reduce((a, b) -> b).orElseThrow();
        String ask = draft.substring(draft.lastIndexOf("</chat-"));
        assertTrue(ask.contains("chose to reply to this message") && ask.contains(older.preview()), ask);
        assertTrue(ask.contains("sí pero el sábado") && ask.contains("Use it as the base"), ask);
        assertTrue(fx(() -> composer.lookup(".composer-banner") != null
                && composer.lookup(".composer-banner").isVisible()), "still a reply to that message once sent");
    }

    /** ⌘I's button while a sent message of mine is edited: that message rewritten, in the box, still an edit. */
    @Test
    void whileEditingMyMessageTheDraftRewritesItInsteadOfReplying() throws Exception {
        svc.sendText(CHAT, "si voy denuevo a las 5", null).get();
        app.unichat.model.Message mine = svc.messages(CHAT).getLast();
        FxWait.until("on the server, so it can be edited",
                () -> svc.messages(CHAT).getLast().status() != app.unichat.model.MessageStatus.SENDING);
        writer(p -> {
            prompts.add(p);
            return "Sí, voy de nuevo a las 5";
        });
        FxWait.onFx(() -> composer.edit(mine));
        FxWait.until("the message in the box to edit", () -> text().equals("si voy denuevo a las 5"));
        press();
        FxWait.until("the rewrite in the box", () -> text().equals("Sí, voy de nuevo a las 5"));
        String rewrite = prompts.stream().filter(p -> p.startsWith("Rewrite a message")).findFirst().orElseThrow();
        assertTrue(rewrite.contains("What it said when sent:\nsi voy denuevo a las 5"), rewrite);
        assertTrue(prompts.stream().noneMatch(p -> p.startsWith("Draft the message")), "never a reply: " + prompts);
        assertTrue(fx(composer::isEditing), "still editing that message, to send as its edit");
    }

    /**
     * The rewrite reaches the window, then the edit ends in the core before the window applies it: the window asks the
     * core as it applies it, which drops it and says it came too late, so it can't go out as a new message.
     */
    @Test
    void aRewriteArrivingAfterTheEditEndedIsNotApplied() throws Exception {
        rewriteWhileTheWindowIsHeld(() -> { }, k -> k.roles(svc).messageBox().cancelMode(CHAT));
    }

    /** Another chat opened in the window before the rewrite is applied: dropped there too, and said (review). */
    @Test
    void aRewriteArrivingAfterAnotherChatOpenedIsNotApplied() throws Exception {
        rewriteWhileTheWindowIsHeld(() -> composer.setChat("!otro:demo"), k -> { });
    }

    /**
     * Edits a message of mine and asks for its rewrite while the window's thread is held; {@code onFxBefore} runs on it
     * before the rewrite arrives, {@code inCore} once the core has handed it over. The rewrite must not land, and the
     * core says it came too late, never that it's ready.
     */
    private void rewriteWhileTheWindowIsHeld(Runnable onFxBefore, java.util.function.Consumer<KeptPlace> inCore)
            throws InterruptedException, java.util.concurrent.ExecutionException {
        KeptPlace kept = KeptPlace.alone();
        List<String> toasts = new java.util.concurrent.CopyOnWriteArrayList<>();
        kept.roles(svc).bars().onToast(t -> toasts.add(t.text())); // this window's toasts, as its frame would show them
        FxWait.onFx(() -> {
            composer = new Composer(svc, errors::add, kept);
            composer.setChat(CHAT);
            stage.setScene(new Scene(composer, 700, 120));
        });
        svc.sendText(CHAT, "si voy denuevo", null).get();
        app.unichat.model.Message mine = svc.messages(CHAT).getLast();
        FxWait.until("on the server", () -> svc.messages(CHAT).getLast().status() != app.unichat.model.MessageStatus.SENDING);
        CountDownLatch asked = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        writer(p -> {
            if (!p.startsWith("Rewrite a message")) return null; // learning: not this test's
            asked.countDown();
            try {
                release.await();
            } catch (InterruptedException e) {
                return null;
            }
            return "Sí, voy de nuevo";
        });
        FxWait.onFx(() -> composer.edit(mine));
        FxWait.until("the message in the box", () -> text().equals("si voy denuevo"));
        press();
        asked.await();
        CountDownLatch fxHeld = new CountDownLatch(1);
        CountDownLatch fxGo = new CountDownLatch(1);
        Platform.runLater(() -> {
            fxHeld.countDown();
            try {
                fxGo.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });
        fxHeld.await();
        Platform.runLater(onFxBefore); // queued behind the hold, before the rewrite is
        CountDownLatch handed = new CountDownLatch(1); // learning starts once the rewrite is with the (held) window
        app.unichat.api.Assistant real = app.unichat.api.Core.assistant();
        if (was == null) was = real;
        app.unichat.api.Core.use((app.unichat.api.Assistant) java.lang.reflect.Proxy.newProxyInstance(
                Thread.currentThread().getContextClassLoader(), new Class<?>[] {app.unichat.api.Assistant.class}, (proxy, m, args) -> {
                    if (m.getName().equals("learn")) {
                        handed.countDown();
                        return null;
                    }
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        boolean learning = app.unichat.api.Core.ai().learnStyle();
        app.unichat.api.Core.ai().setLearnStyle(true);
        release.countDown();
        handed.await();
        app.unichat.api.Core.ai().setLearnStyle(learning);
        inCore.accept(kept);
        fxGo.countDown();
        FxWait.settled();
        assertFalse(text().contains("Sí, voy de nuevo"), "the rewrite never lands in a box no longer editing it: " + text());
        FxWait.until("too late, said", () -> toasts.contains(app.unichat.support.I18n.t("composer.rewriteGone")));
        assertFalse(toasts.stream().anyMatch(e -> e.startsWith(app.unichat.support.I18n.t("composer.draftReady", "").substring(0, 8))),
                "never ready: " + toasts);
    }

    @Test
    void gapsInBracketsLetTheDraftSearchTheWebAndNothingElseDoes() throws Exception {
        List<Boolean> searched = new ArrayList<>();
        app.unichat.service.compose.AiWriter plain = new app.unichat.service.compose.AiWriter() {
            // Learning how the person writes calls the program too: only the drafts count here.
            @Override public String write(String p) {
                if (p.startsWith("Draft the message")) searched.add(false);
                return "listo";
            }
            @Override public app.unichat.service.compose.AiWriter searching() {
                return p -> {
                    if (p.startsWith("Draft the message")) searched.add(true);
                    return "listo, buscado";
                };
            }
        };
        writer(plain);
        write("es a las [hora del partido]");
        press();
        FxWait.until("the draft", () -> text().equals("listo, buscado"));
        write("es a las 8");
        press();
        FxWait.until("the draft", () -> text().equals("listo"));
        assertEquals(true, searched.get(searched.size() - 2), "a [gap]: it may search the web");
        assertEquals(false, searched.get(searched.size() - 1), "no gap: no web");
    }

    @Test
    void aGapTheDraftCouldNotFillIsSelectedToTypeIt() throws Exception {
        writer(p -> "Nos vemos a las 8 en [la dirección]");
        write("nos vemos a las [hora] en [la dirección]");
        press();
        FxWait.until("the draft in the box", () -> text().startsWith("Nos vemos a las 8"));
        assertEquals("[la dirección]", fx(() -> ((TextArea) composer.lookup(".text-area")).getSelectedText()));
    }

    @Test
    void theDraftLandsInTheBoxAndIsNotSent() throws Exception {
        int before = svc.messages(CHAT).size();
        writer(p -> {
            prompts.add(p);
            return "Claro, voy";
        });
        FxWait.onFx(() -> ((TextArea) composer.lookup(".text-area")).setText("dile que sí"));
        press();
        FxWait.until("the draft in the box", () -> text().equals("Claro, voy"));
        assertEquals(before, svc.messages(CHAT).size(), "only a draft");
        String last = svc.messages(CHAT).get(before - 1).preview();
        String draft = prompts.stream().filter(p -> p.startsWith("Draft the message")).reduce((a, b) -> b).orElseThrow(); // learning comes after
        assertTrue(draft.contains(last), "the chat goes along");
        assertTrue(draft.contains("dile que sí"), "what was written, as the idea");
    }

    /**
     * [+] or [-] written with the text, as [gaps] are, and the draft button: what's written comes back longer, or shorter
     * and more focused, as an edit (⌘Z brings it back), never sent, and without searching the web.
     */
    @Test
    void aPlusOrMinusWrittenWithTheTextMakesItLongerOrShorter() throws Exception {
        int before = svc.messages(CHAT).size();
        List<Boolean> searched = new ArrayList<>();
        writer(new app.unichat.service.compose.AiWriter() {
            @Override public String write(String p) {
                if (!p.startsWith("Draft the message")) return "listo"; // learning how the person writes calls it too
                prompts.add(p);
                searched.add(false);
                return p.contains("Expand it") ? "Sí, nos vemos el sábado. Llevo algo de comer, ¿te parece?" : "Sí, el sábado";
            }

            @Override public app.unichat.service.compose.AiWriter searching() {
                return p -> {
                    searched.add(true);
                    return "buscado";
                };
            }
        });
        write("Sí, nos vemos el sábado [+]");
        press();
        FxWait.until("longer, in the box", () -> text().startsWith("Sí, nos vemos el sábado. Llevo"));
        String longer = prompts.getLast();
        assertTrue(longer.contains("Expand it") && !longer.contains("[+]") && longer.contains(svc.messages(CHAT).get(before - 1).preview()),
                "what was written, without the mark, with the chat");
        write(text() + " [-]");
        press();
        FxWait.until("shorter, in the box", () -> text().equals("Sí, el sábado"));
        assertTrue(prompts.getLast().contains("Condense it"));
        assertEquals(List.of(false, false), searched, "a mark isn't a gap: no web");
        assertEquals(before, svc.messages(CHAT).size(), "never sent");
        FxWait.onFx(() -> ((TextArea) composer.lookup(".text-area")).undo());
        assertEquals("Sí, nos vemos el sábado. Llevo algo de comer, ¿te parece? [-]", text(), "⌘Z brings back what was there");
    }

    /** With the AI on, the empty box says how to ask it for more, less or a fact; without it, only "Escribe un mensaje". */
    @Test
    void theEmptyBoxSaysWhatTheMarksDoWhileTheAiIsOn() throws Exception {
        String on = fx(() -> ((TextArea) composer.lookup(".text-area")).getPromptText());
        assertTrue(on.contains("[+]") && on.contains("[-]"), on);
        FxWait.onFx(() -> AiButtons.show(false));
        assertEquals("Escribe un mensaje", fx(() -> ((TextArea) composer.lookup(".text-area")).getPromptText()));
    }

    private Button fixButton() { return (Button) composer.lookup(".ai-fix-button"); }

    private void pressFix(app.unichat.service.compose.AiWriter w) throws InterruptedException {
        FxWait.onFx(() -> {
            app.unichat.service.WindowViews.ofItsOwn(svc).composing().useFixWriter(() -> w);
            fixButton().fire();
        });
    }

    private void write(String text) throws InterruptedException {
        FxWait.onFx(() -> ((TextArea) composer.lookup(".text-area")).setText(text));
    }

    @Test
    void correctingSendsOnlyTheTextAndCanBeUndone() throws Exception {
        int before = svc.messages(CHAT).size();
        write("como estas 5€ 😀");
        pressFix(p -> {
            prompts.add(p);
            return "¿Cómo estás? 5€ 😀";
        });
        FxWait.until("the corrected text in the box", () -> text().equals("¿Cómo estás? 5€ 😀"));
        assertEquals(before, svc.messages(CHAT).size(), "never sent");
        assertTrue(prompts.get(0).contains("como estas 5€ 😀"));
        assertFalse(prompts.get(0).contains(svc.messages(CHAT).get(before - 1).preview()), "the chat stays here");
        FxWait.onFx(() -> ((TextArea) composer.lookup(".text-area")).undo());
        assertEquals("como estas 5€ 😀", text());
    }

    @Test
    void itSaysItsWorkingAndThenHowItWent() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        write("ola");
        pressFix(p -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                return null;
            }
            return "Hola";
        });
        FxWait.until("working, as the core says", () -> composer.lookupAll(".ai-status").stream().anyMatch(javafx.scene.Node::isVisible));
        assertTrue(fx(() -> composer.lookupAll(".ai-status .label").stream()
                .anyMatch(n -> ((javafx.scene.control.Label) n).getText().startsWith("Corrigiendo el texto con "))));
        release.countDown();
        FxWait.until("the corrected text in the box", () -> text().equals("Hola"));
        assertFalse(fx(() -> composer.lookupAll(".ai-status").stream().anyMatch(javafx.scene.Node::isVisible)), "done");
        assertTrue(errors.get(0).startsWith("Texto corregido"), errors.toString());
    }

    @Test
    void holdingTheShortcutDoesNotCancelWhatItStarted() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        List<Boolean> cancelled = new java.util.concurrent.CopyOnWriteArrayList<>();
        write("ola");
        FxWait.onFx(() -> {
            app.unichat.service.WindowViews.ofItsOwn(svc).composing().useFixWriter(() -> new app.unichat.service.compose.AiWriter() {
                @Override public @Nullable String write(String p) {
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        return null;
                    }
                    return "Hola";
                }

                @Override public void cancel() {
                    cancelled.add(true);
                    release.countDown();
                }
            });
            composer.aiKeyPressed(app.unichat.api.KeyAction.AI_FIX);
            composer.aiKeyPressed(app.unichat.api.KeyAction.AI_FIX);
        });
        FxWait.settled(); // what the window told has reached the core
        FxWait.until("working", () -> composer.lookupAll(".ai-status").stream().anyMatch(javafx.scene.Node::isVisible));
        assertTrue(cancelled.isEmpty(), "a repeat of the same press");
        FxWait.onFx(() -> {
            composer.aiKeyReleased();
            composer.aiKeyPressed(app.unichat.api.KeyAction.AI_FIX);
        });
        FxWait.until("a new press cancels, as the button does", () -> cancelled.size() == 1);
    }

    @Test
    void whatWasWrittenMeanwhileIsNotLost() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        write("hola");
        pressFix(p -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                return null;
            }
            return "Hola.";
        });
        write("hola, y otra cosa");
        FxWait.settled(); // what the window told has reached the core: released before, on CI the fix came back first
        release.countDown();
        FxWait.until("a message about how it went", () -> !errors.isEmpty());
        assertEquals("hola, y otra cosa", text());
    }

    @Test
    void correctingNothingAsksForTextAndRightTextIsSaid() throws Exception {
        pressFix(p -> "no debería correr");
        FxWait.until("a message about how it went", () -> !errors.isEmpty());
        assertEquals(app.unichat.service.compose.AiLooks.FIX.nothing(), errors.get(0));
        errors.clear();
        write("Todo bien.");
        pressFix(p -> "Todo bien.");
        FxWait.until("a message about how it went", () -> !errors.isEmpty());
        assertEquals("El texto ya estaba bien", errors.get(0));
    }

    @Test
    void aCorrectionFollowsItsChat() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        write("ola");
        pressFix(p -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                return null;
            }
            return "Hola";
        });
        FxWait.onFx(() -> composer.setChat("!otro:demo"));
        release.countDown();
        // That it went to its chat's draft: the core may have offered it to the box first, not yet hearing the move.
        String elsewhere = app.unichat.support.I18n.t("composer.fixedElsewhere");
        FxWait.until("the correction in its chat's draft", () -> errors.contains(elsewhere));
        assertEquals("", text());
        FxWait.onFx(() -> composer.setChat(CHAT));
        assertEquals("Hola", text());
    }

    @Test
    void itStaysInItsChatIfThePersonMoved() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        writer(p -> {
            try {
                release.await();
            } catch (InterruptedException e) {
                return null;
            }
            return "Para familia";
        });
        press();
        FxWait.onFx(() -> composer.setChat("!otro:demo"));
        release.countDown();
        FxWait.until("a message about how it went", () -> !errors.isEmpty()); // it says it went to the other chat
        assertEquals("", text());
        FxWait.onFx(() -> composer.setChat(CHAT));
        assertEquals("Para familia", text());
    }

    @Test
    void pressedAgainItCancelsAndFailuresAreSaid() throws Exception {
        CountDownLatch cancelled = new CountDownLatch(1);
        writer(new app.unichat.service.compose.AiWriter() {
            @Override public @Nullable String write(String p) throws AiFailure {
                try {
                    cancelled.await();
                } catch (InterruptedException ignored) {
                    // Same as cancelled.
                }
                return null;
            }

            @Override public void cancel() { cancelled.countDown(); }
        });
        press();
        // The core says the draft is going, a step after the press: on CI's Linux the button was read before it had.
        FxWait.until("the button offers to cancel", () -> button().getAccessibleText().equals("Cancelar el borrador con IA"));
        press(); // pressed again: the focus is on the button
        FxWait.until("the button back to idle", () -> button().getAccessibleText().equals(app.unichat.service.compose.AiLooks.REPLY.idle()));
        FxWait.until("the box has the focus back (review)", () -> stage.getScene().getFocusOwner() == composer.lookup(".composer-input"));
        assertEquals("", text());
        assertTrue(errors.isEmpty());

        writer(p -> { throw new AiFailure("Claude Code no pudo responder: Not logged in"); });
        press();
        FxWait.until("a message about how it went", () -> !errors.isEmpty());
        assertTrue(errors.get(0).contains("Not logged in"));
    }

    /** A draft ending while the person types elsewhere leaves the focus there (review: it jumped into the box). */
    @Test
    void aDraftEndingLeavesTheFocusWhereThePersonWent() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        writer(new app.unichat.service.compose.AiWriter() {
            @Override public @Nullable String write(String p) {
                try {
                    done.await();
                } catch (InterruptedException ignored) {
                    // Same as done.
                }
                return null;
            }

            @Override public void cancel() { done.countDown(); }
        });
        javafx.scene.control.TextField elsewhere = FxWait.fx(() -> {
            javafx.scene.control.TextField f = new javafx.scene.control.TextField();
            stage.getScene().setRoot(new javafx.scene.layout.VBox(f, composer));
            return f;
        });
        press();
        FxWait.until("writing", () -> !button().getAccessibleText().equals(app.unichat.service.compose.AiLooks.REPLY.idle()));
        FxWait.onFx(elsewhere::requestFocus);
        done.countDown(); // it ends with nothing (failed or empty)
        FxWait.until("the button back to idle", () -> button().getAccessibleText().equals(app.unichat.service.compose.AiLooks.REPLY.idle()));
        FxWait.settled();
        assertTrue(fx(() -> stage.getScene().getFocusOwner() == elsewhere), "the focus stays where the person went");
    }

    /** ⌃I from a message's row: the draft done, the box has the focus, where the person goes on (review: it stayed on the row). */
    @Test
    void aDraftAskedFromElsewhereGivesTheBoxTheFocusWhenDone() throws Exception {
        CountDownLatch done = new CountDownLatch(1);
        writer(new app.unichat.service.compose.AiWriter() {
            @Override public @Nullable String write(String p) {
                try {
                    done.await();
                } catch (InterruptedException ignored) {
                    // Same as done.
                }
                return null;
            }

            @Override public void cancel() { done.countDown(); }
        });
        javafx.scene.control.TextField row = FxWait.fx(() -> {
            javafx.scene.control.TextField f = new javafx.scene.control.TextField();
            stage.getScene().setRoot(new javafx.scene.layout.VBox(f, composer));
            return f;
        });
        FxWait.onFx(row::requestFocus);
        FxWait.onFx(() -> composer.aiKeyPressed(app.unichat.api.KeyAction.AI_DRAFT));
        FxWait.until("writing", () -> !button().getAccessibleText().equals(app.unichat.service.compose.AiLooks.REPLY.idle()));
        done.countDown();
        FxWait.until("the box has the focus", () -> stage.getScene().getFocusOwner() == composer.lookup(".composer-input"));
    }

    /** A chat opened has its voice notes heard ahead once (review: the box and the window each asked). */
    @Test
    void aChatOpenedIsHeardAheadOnce() throws Exception {
        app.unichat.api.Assistant real = app.unichat.api.Core.assistant();
        was = real;
        List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
        app.unichat.api.Core.use((app.unichat.api.Assistant) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[] {app.unichat.api.Assistant.class}, (proxy, m, args) -> {
                    if (m.getName().equals("voiceNotesToHear")) {
                        List<?> chat = (List<?>) args[0];
                        asked.add(chat.isEmpty() ? "" : ((app.unichat.model.Message) chat.getFirst()).chatId());
                        return List.of();
                    }
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        boolean hearing = app.unichat.api.Core.ai().hearVoiceNotes();
        app.unichat.api.Core.ai().setHearVoiceNotes(true);
        try {
            FxWait.onFx(() -> composer.setChat("!otro:demo"));
            FxWait.settled();
            FxWait.until("the first chat heard ahead", () -> !asked.isEmpty());
            FxWait.onFx(() -> composer.setChat(CHAT));
            FxWait.settled();
            FxWait.until("the second chat heard ahead", () -> asked.contains(CHAT)); // after the first's, in turn
            assertEquals(1, asked.indexOf(CHAT), "the first chat heard once before the second: " + asked);
        } finally {
            app.unichat.api.Core.ai().setHearVoiceNotes(hearing);
        }
    }

    @Test
    void theDraftDoesNotWaitForLearningWhichComesAfter() throws Exception {
        app.unichat.assist.WritingStyle.get().addCorrection("algo nuevo", "que aprender"); // something to learn
        CountDownLatch learning = new CountDownLatch(1);
        List<String> order = new java.util.concurrent.CopyOnWriteArrayList<>();
        writer(p -> {
            if (p.startsWith("Draft the message")) {
                order.add("draft");
                return "Claro, voy";
            }
            order.add("learn");
            try {
                learning.await(); // learning takes its time: the draft must not wait for it
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return null;
        });
        press();
        FxWait.until("the draft in the box, while learning hasn't finished", () -> text().equals("Claro, voy"));
        FxWait.until("learning, started after the draft", () -> order.contains("learn"));
        assertEquals(List.of("draft", "learn"), order);
        learning.countDown();
        app.unichat.assist.WritingStyle.get().forget();
    }

    @Test
    void lookingUpGapsSaysItsSearchingTheWeb() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        writer(new app.unichat.service.compose.AiWriter() {
            @Override public String write(String p) { return "listo"; }
            @Override public app.unichat.service.compose.AiWriter searching() {
                return p -> {
                    try {
                        if (p.startsWith("Draft the message")) release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                    return "listo, buscado";
                };
            }
        });
        write("es a las [hora del partido]");
        press();
        FxWait.until("the working line says it's searching", () -> composer.lookupAll(".ai-status .label").stream()
                .anyMatch(n -> ((javafx.scene.control.Label) n).getText().startsWith("Buscando en internet con ")));
        release.countDown();
        FxWait.until("the draft", () -> text().equals("listo, buscado"));
    }

    @Test
    void aDraftThePersonEmptiedTeachesNothing() throws Exception {
        app.unichat.assist.WritingStyle style = app.unichat.assist.WritingStyle.get();
        boolean learns = app.unichat.assist.AiSettings.learnStyle();
        app.unichat.assist.AiSettings.setLearnStyle(false); // learning would use up the corrections this test looks at
        try {
            style.forget();
            writer(p -> "Claro, voy");
            press();
            FxWait.until("the draft in the box", () -> text().equals("Claro, voy"));
            write("");
            write("ok");
            send();
            // A correction is saved off the FX thread, so "none" is only known once a later one arrives: a real one,
            // from a draft that is sent changed.
            press();
            FxWait.until("the second draft in the box", () -> text().equals("Claro, voy"));
            write("Claro, ya voy");
            send();
            FxWait.until("the real correction saved", () -> !style.pending().isEmpty());
            assertEquals(1, style.pending().size(), "no false correction: " + style.pending());
            StyleCorrection c = style.pending().get(0);
            assertEquals(List.of("Claro, voy", "Claro, ya voy"), List.of(c.draft(), c.sent()));
            assertTrue(c.context() != null && !c.context().isBlank(), "what it answered goes with it");
        } finally {
            app.unichat.assist.AiSettings.setLearnStyle(learns);
            style.forget();
        }
    }

    @Test
    void aCorrectedDraftIsLearnedFromOnceSent() throws Exception {
        app.unichat.assist.WritingStyle style = app.unichat.assist.WritingStyle.get();
        boolean learns = app.unichat.assist.AiSettings.learnStyle();
        app.unichat.assist.AiSettings.setLearnStyle(true);
        try {
            style.forget();
            List<String> learned = new java.util.concurrent.CopyOnWriteArrayList<>();
            writer(p -> {
                if (p.startsWith("Draft the message")) return "Claro, voy";
                learned.add(p);
                // Only the run with the correction writes this: once it's saved, that run (the last one) is done.
                return p.contains("«Claro, voy» → «Claro, ya voy»") ? "- escribe ya voy" : "- frases cortas";
            });
            press();
            FxWait.until("the draft in the box", () -> text().equals("Claro, voy"));
            write("Claro, ya voy");
            send();
            FxWait.until("learned from the correction, with no other draft asked", () -> learned.stream()
                    .anyMatch(p -> p.contains("«Claro, voy» → «Claro, ya voy»")));
            FxWait.until("the style saved", () -> style.text().equals("- escribe ya voy"));
            assertTrue(style.pending().isEmpty(), "used up");
        } finally {
            app.unichat.assist.AiSettings.setLearnStyle(learns);
            style.forget();
        }
    }

    @Test
    void anotherMessageSentInsteadOfTheDraftIsNotACorrection() throws Exception {
        app.unichat.assist.WritingStyle style = app.unichat.assist.WritingStyle.get();
        boolean learns = app.unichat.assist.AiSettings.learnStyle();
        app.unichat.assist.AiSettings.setLearnStyle(false); // learning would use up the corrections this test looks at
        try {
            style.forget();
            writer(p -> "Perfecto, nos vemos a las 5 en el café");
            press();
            FxWait.until("the draft in the box", () -> text().equals("Perfecto, nos vemos a las 5 en el café"));
            write("oye, ¿viste el partido de anoche?");
            send();
            // Saved off the FX thread: "none" is only known once a later, real correction arrives.
            press();
            FxWait.until("the second draft in the box", () -> text().equals("Perfecto, nos vemos a las 5 en el café"));
            write("perfecto, nos vemos a las 5 en el café!!");
            send();
            FxWait.until("the real correction saved", () -> !style.pending().isEmpty());
            assertEquals(List.of("perfecto, nos vemos a las 5 en el café!!"), style.pending().stream()
                    .map(StyleCorrection::sent).toList(), "the other message isn't a correction");
        } finally {
            app.unichat.assist.AiSettings.setLearnStyle(learns);
            style.forget();
        }
    }

    private void send() throws InterruptedException {
        FxWait.onFx(() -> ((Button) composer.lookup(".send-button")).fire());
    }

    @Test
    void aSoundSaysTheDraftOrTheFixIsReadyButNotAFailure() throws Exception {
        java.util.concurrent.atomic.AtomicInteger played = new java.util.concurrent.atomic.AtomicInteger();
        java.util.function.Consumer<short[]> real = app.unichat.assist.ReadySound.player;
        app.unichat.assist.ReadySound.player = s -> played.incrementAndGet();
        try {
            writer(p -> "Claro, voy");
            press();
            FxWait.until("the draft in the box", () -> text().equals("Claro, voy"));
            write("ola");
            pressFix(p -> "Hola");
            FxWait.until("the corrected text in the box", () -> text().equals("Hola"));
            FxWait.until("two sounds", () -> played.get() >= 2);
            assertEquals(2, played.get(), "one for the draft, one for the fix");
            pressFix(p -> { throw new AiFailure("no anda"); });
            FxWait.until("the failure said", () -> errors.contains("no anda"));
            // A sound plays off the FX thread, so "none" is only known once a later one arrives: another fix.
            write("ola");
            pressFix(p -> "Hola");
            FxWait.until("the next fix's sound", () -> played.get() >= 3);
            assertEquals(3, played.get(), "a failure plays nothing");
        } finally {
            app.unichat.assist.ReadySound.player = real;
        }
    }

    @Test
    void itsHiddenUnlessTurnedOn() throws Exception {
        assertTrue(fx(() -> button().isVisible()));
        FxWait.onFx(() -> AiButtons.show(false));
        assertFalse(fx(() -> button().isVisible()));
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}
