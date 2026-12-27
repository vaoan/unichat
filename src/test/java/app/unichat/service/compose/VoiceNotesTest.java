package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.Recording;
import app.unichat.api.VoiceNotes;
import app.unichat.model.Message;
import app.unichat.model.VoiceNote;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.support.ManualLater;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.DoubleConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A voice note as the core records and sends it for a window's box (its work run at once). */
class VoiceNotesTest {
    /** A recording that lasts {@code ms}, as loud as {@code level}, telling what was done with it. */
    static final class Fake implements Recording {
        volatile long ms;
        volatile double level = 0.3;
        volatile boolean sound = true;
        final List<String> done = new CopyOnWriteArrayList<>();

        @Override public void start() { done.add("start"); }
        @Override public long durationMs() { return ms; }
        @Override public double level() { return level; }
        @Override public boolean anySound() { return sound; }
        @Override public VoiceNote stop() {
            done.add("stop");
            return new VoiceNote(Path.of("voice-1.ogg"), ms, List.of(1, 2));
        }
        @Override public void cancel() { done.add("cancel"); }
        @Override public CompletableFuture<VoiceNote> improve(VoiceNote note, DoubleConsumer installing, Runnable failed) {
            done.add("improve");
            return CompletableFuture.completedFuture(note);
        }
        @Override public void deleteRaw() { done.add("deleteRaw"); }
    }

    /** The demo, telling the voice notes sent. */
    static final class Heard extends ScriptedChatService {
        final List<String> voice = new CopyOnWriteArrayList<>();

        @Override public CompletableFuture<Void> sendVoice(String chatId, VoiceNote note, @Nullable String replyToId) {
            voice.add(chatId + ":" + note.durationMs() + (replyToId == null ? "" : "↩" + replyToId));
            return CompletableFuture.completedFuture(null);
        }
    }

    private final Heard svc = new Heard();
    private final Fake rec = new Fake();
    private final WindowStates states = WindowStates.inMemory();
    private final ManualLater later = new ManualLater();
    /** The core's work: at once, unless held (the mic waiting for the system's question). */
    private final Held work = new Held();
    private final WindowViews views = WindowViews.start(svc, states, later, Clock.systemUTC(), work);
    private final MessageBox box = views.composing().box("w");
    private final List<String> toasts = new CopyOnWriteArrayList<>();
    private String chat;
    private String other;

    @BeforeEach
    void setUp() {
        views.bars("w").onToast(t -> toasts.add(t.text()));
        Core.use(new Mic(rec));
        chat = svc.chats().get(0).id();
        other = svc.chats().get(1).id();
    }

    @AfterEach
    void stop() {
        Core.use(VoiceNotes.NONE);
        WindowViews.forget(svc);
        svc.stop();
    }

    @Test
    void aNoteRecordedGoesCleanedUpAnsweringTheReply() throws Exception {
        Message theirs = svc.messages(chat).stream().filter(m -> !m.outgoing()).findFirst().orElseThrow();
        box.reply(chat, theirs.id());
        box.record(chat).get();
        assertTrue(box.view(chat).recording());
        rec.ms = 1200;
        assertEquals(new MessageBox.Voice(true, 1200, 0.6, true), box.voice(), "as loud as twice its level, up to 1");
        box.sendVoice(chat);
        assertEquals(List.of(chat + ":1200↩" + theirs.id()), svc.voice);
        assertEquals(List.of("start", "stop", "improve", "deleteRaw"), rec.done);
        assertFalse(box.view(chat).recording());
        assertEquals(MessageBox.Mode.NONE, box.view(chat).mode(), "the reply was the note's");
        assertTrue(box.view(chat).statuses().isEmpty(), "prepared and gone");
    }

    @Test
    void aNoteUnder700MsIsDroppedAndSaid() throws Exception {
        box.record(chat).get();
        rec.ms = VoiceNoting.MIN_MS - 1;
        box.sendVoice(chat);
        assertTrue(svc.voice.isEmpty());
        assertEquals(List.of(I18n.t("composer.voiceTooShort")), toasts);
    }

    @Test
    void changingChatDiscardsTheRecording() throws Exception {
        box.record(chat).get();
        states.of("w").open(other);
        assertFalse(box.view(other).recording());
        assertTrue(rec.done.contains("cancel"));
        assertEquals(List.of(I18n.t("composer.recordingDiscarded")), toasts);
        box.sendVoice(other);
        assertTrue(svc.voice.isEmpty(), "nothing left to send");
    }

    @Test
    void aMicGivingPureSilenceIsGivenUpAndSaid() throws Exception {
        box.record(chat).get();
        rec.sound = false;
        rec.ms = VoiceNoting.SILENT_MS - 1;
        later.runDue(VoiceNoting.CHECK_MS);
        assertTrue(box.voice().recording(), "a quiet room for a moment");
        rec.ms = VoiceNoting.SILENT_MS;
        later.runDue(VoiceNoting.CHECK_MS); // the core's own timer: no window has to ask
        assertTrue(rec.done.contains("cancel"), "given up before any window asked");
        assertFalse(box.voice().recording());
        assertEquals(1, toasts.size());
        assertTrue(toasts.getFirst().startsWith(I18n.t("voiceBar.silent").substring(0, 20)), toasts.toString());
    }

    @Test
    void noMicSaysWhy() throws Exception {
        Core.use(new VoiceNotes() {
            @Override public Recording record() throws IOException { throw new IOException("No hay micrófono"); }
            @Override public boolean enhancerOn() { return false; }
            @Override public void setEnhancerOn(boolean on) { /* kept nowhere */ }
        });
        box.record(chat).get();
        assertFalse(box.view(chat).recording());
        assertEquals(List.of("No hay micrófono"), toasts);
    }

    @Test
    void discardingLeavesNothingAndAWindowGoneDiscardsToo() throws Exception {
        box.record(chat).get();
        box.discardVoice();
        assertEquals(List.of("start", "cancel"), rec.done);
        assertTrue(toasts.isEmpty(), "the person discarded it: nothing to say");
        box.record(chat).get();
        states.gone("w");
        assertEquals(2, rec.done.stream().filter("cancel"::equals).count());
    }

    /** Runs what it's given at once, or keeps it while {@code holding} until {@link #release}. */
    static final class Held implements java.util.concurrent.Executor {
        volatile boolean holding;
        private final List<Runnable> kept = new CopyOnWriteArrayList<>();

        @Override public void execute(Runnable r) {
            if (holding) kept.add(r);
            else r.run();
        }

        void release() {
            holding = false;
            List<Runnable> now = List.copyOf(kept);
            kept.clear();
            now.forEach(Runnable::run);
        }
    }

    @Test
    void changingChatWhileTheMicOpensDiscardsIt() throws Exception {
        work.holding = true; // the system asks whether the mic may be used
        var opened = box.record(chat);
        states.of("w").open(other);
        work.release(); // allowed, now that the person is elsewhere
        opened.get();
        assertEquals(List.of("cancel"), rec.done, "never started");
        assertFalse(box.view(other).recording());
        assertFalse(box.view(chat).recording());
        assertEquals(List.of(I18n.t("composer.recordingDiscarded")), toasts);
        box.sendVoice(other);
        assertTrue(svc.voice.isEmpty(), "nothing went to the chat left");
    }

    @Test
    void aWindowGoneWhileTheMicOpensLeavesItClosed() throws Exception {
        work.holding = true;
        var opened = box.record(chat);
        states.gone("w");
        work.release();
        opened.get();
        assertEquals(List.of("cancel"), rec.done, "the mic is closed as it comes, never started");
    }

    @Test
    void theBarShowsOnlyInTheChatItRecordsFor() throws Exception {
        box.record(chat).get();
        assertTrue(box.view(chat).recording());
        assertFalse(box.view(other).recording(), "asked of another chat, it isn't that one's");
    }

    @Test
    void aNoteAtItsLongestGoesByItselfSaid() throws Exception {
        box.record(chat).get();
        rec.ms = VoiceNoting.LONGEST - 1;
        later.runDue(VoiceNoting.CHECK_MS);
        assertTrue(box.view(chat).recording());
        rec.ms = VoiceNoting.LONGEST;
        later.runDue(VoiceNoting.CHECK_MS);
        assertFalse(box.view(chat).recording());
        assertEquals(List.of(chat + ":" + VoiceNoting.LONGEST), svc.voice);
        assertEquals(I18n.t("composer.voiceLongest"), toasts.getFirst());
        later.runDue(VoiceNoting.CHECK_MS);
        assertEquals(1, svc.voice.size(), "sent once: nothing looks at it any more");
    }

    @Test
    void aBoxLetGoForRoomStopsItsRecording() throws Exception {
        box.record(chat).get();
        for (int i = 0; i < Composing.KEPT; i++) views.composing().box("other-" + i); // as many windows as are kept
        assertFalse(views.composing().keeps("w"));
        assertTrue(rec.done.contains("cancel"), "its microphone closed: " + rec.done);
    }

    @Test
    void aBoxMadeAgainHasItsOwnAi() {
        var _ = views.composing().writing("w");
        for (int i = 0; i < Composing.KEPT; i++) views.composing().box("other-" + i);
        var writing = views.composing().writing("w"); // let go for room with its box, both made again
        assertTrue(views.composing().keeps("w"));
        assertEquals(((Box) views.composing().box("w")).ai(), ((WindowWriting) writing).ai(), "the AI around the box kept");
    }

    @Test
    void theSessionStoppedEndsEveryBoxAndKeepsNoneFromThen() throws Exception {
        box.record(chat).get();
        views.composing().stop();
        assertTrue(rec.done.contains("cancel"), "its microphone closed");
        assertFalse(views.composing().keeps("w"));
        var _ = views.composing().box("late");
        assertFalse(views.composing().keeps("late"), "a session ended keeps nothing");
    }

    /** A microphone handing out {@code rec}. */
    private record Mic(Recording rec) implements VoiceNotes {
        @Override public Recording record() { return rec; }
        @Override public boolean enhancerOn() { return false; }
        @Override public void setEnhancerOn(boolean on) { /* kept nowhere */ }
    }
}
