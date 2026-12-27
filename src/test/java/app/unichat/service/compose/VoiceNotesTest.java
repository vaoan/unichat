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
    private final WindowViews views = WindowViews.start(svc, states, new ManualLater(), Clock.systemUTC(), Runnable::run);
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
        assertTrue(box.voice().recording(), "a quiet room for a moment");
        rec.ms = VoiceNoting.SILENT_MS;
        assertFalse(box.voice().recording());
        assertTrue(rec.done.contains("cancel"));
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

    /** A microphone handing out {@code rec}. */
    private record Mic(Recording rec) implements VoiceNotes {
        @Override public Recording record() { return rec; }
        @Override public boolean enhancerOn() { return false; }
        @Override public void setEnhancerOn(boolean on) { /* kept nowhere */ }
    }
}
