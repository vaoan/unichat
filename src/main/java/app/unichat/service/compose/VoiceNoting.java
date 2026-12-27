package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.Recording;
import app.unichat.model.VoiceNote;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.support.Os;
import org.jspecify.annotations.Nullable;

import java.nio.file.Files;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * One box's voice note: the microphone opened (it can wait for the system's permission question), what's recorded
 * while the window draws its bar, and sending it: a note under 700 ms is dropped, then it's cleaned up (which takes
 * seconds: a status line says so) and sent in its chat's turn. A mic giving pure silence for 2.5 s is given up, said; a
 * recording whose chat the window leaves is discarded, said.
 */
final class VoiceNoting {
    /** The shortest note that goes. */
    static final long MIN_MS = 700;
    /** Pure silence this long means the system gives nothing, not a quiet room. */
    static final long SILENT_MS = 2_500;
    /** The status line's id while a note is prepared. */
    static final String PREPARING = "voice";

    private final ChatService svc;
    private final Executor work;
    private final Consumer<String> say;
    private final Runnable changed;
    private final Supplier<Sending> sending;
    /** The recording and its chat, while one goes on; how many notes are being prepared. Guarded by this. */
    private @Nullable Recording recording;
    private @Nullable String chat;
    private int preparing;

    VoiceNoting(ChatService svc, Executor work, Consumer<String> say, Runnable changed, Supplier<Sending> sending) {
        this.svc = svc;
        this.work = work;
        this.say = say;
        this.changed = changed;
        this.sending = sending;
    }

    /** Opens the microphone and starts recording for {@code chatId}; done once it records, or it said why not. */
    CompletableFuture<Void> record(String chatId) {
        synchronized (this) {
            if (recording != null) return CompletableFuture.completedFuture(null);
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        work.execute(() -> {
            try {
                Recording r = Core.voice().record();
                synchronized (this) {
                    recording = r;
                    chat = chatId;
                }
                r.start();
                changed.run();
            } catch (Exception e) {
                say.accept(e.getMessage() != null ? e.getMessage() : I18n.t("composer.micFailed"));
            } finally {
                done.complete(null);
            }
        });
        return done;
    }

    /** The recording as the bar draws it; a mic that gives pure silence is given up here. */
    MessageBox.Voice voice() {
        Recording r;
        synchronized (this) {
            r = recording;
        }
        if (r == null) return new MessageBox.Voice(false, 0, 0, false);
        long ms = r.durationMs();
        boolean sound = r.anySound();
        if (ms >= SILENT_MS && !sound) {
            discard(I18n.t(Os.mac() ? "voiceBar.silentMac" : "voiceBar.silent"));
            return new MessageBox.Voice(false, 0, 0, false);
        }
        return new MessageBox.Voice(true, ms, Math.min(1, r.level() * 2), sound);
    }

    /** Whether a note is being prepared to go (its status line shows). */
    synchronized boolean preparing() { return preparing > 0; }

    /** The window shows {@code chatId}: a recording of another chat is discarded, said. */
    void opened(@Nullable String chatId) {
        boolean other;
        synchronized (this) {
            other = recording != null && !java.util.Objects.equals(chat, chatId);
        }
        if (other) discard(I18n.t("composer.recordingDiscarded"));
    }

    /** Ends the recording, leaving nothing behind; {@code message} says why (null: the person discarded it). */
    void discard(@Nullable String message) {
        Recording r = end();
        if (r == null) return;
        work.execute(() -> {
            try {
                r.cancel();
            } catch (Exception e) {
                System.err.println("Could not discard a recording: " + e.getClass().getSimpleName());
            }
        });
        if (message != null) say.accept(message);
    }

    /** Sends the recording, answering {@code reply}: dropped when too short, cleaned up, then in its chat's turn. */
    void send(@Nullable String reply) {
        String to;
        Recording r;
        synchronized (this) {
            to = chat;
            r = recording;
            if (r == null || to == null) return;
            recording = null;
            chat = null;
            preparing++;
        }
        changed.run();
        String toChat = to;
        work.execute(() -> {
            try {
                VoiceNote note = r.stop();
                if (note.durationMs() < MIN_MS) {
                    r.deleteRaw();
                    Files.deleteIfExists(note.file());
                    say.accept(I18n.t("composer.voiceTooShort"));
                    return;
                }
                boolean[] told = {false};
                VoiceNote improved = r.improve(note, installing -> {
                    if (told[0]) return;
                    told[0] = true;
                    say.accept(I18n.t("composer.installingEnhancer"));
                }, () -> say.accept(I18n.t("composer.voiceNotCleaned"))).get();
                r.deleteRaw();
                sending.get().inTurn(toChat, () -> svc.sendVoice(toChat, improved, reply).exceptionally(err -> {
                    say.accept(I18n.t("composer.voiceSendFailed"));
                    return null;
                }));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                say.accept(I18n.t("composer.voiceSaveFailed"));
            } catch (Exception e) {
                say.accept(I18n.t("composer.voiceSaveFailed"));
            } finally {
                synchronized (this) {
                    preparing--;
                }
                changed.run(); // sent (it shows in the chat) or failed (said so)
            }
        });
    }

    private @Nullable Recording end() {
        Recording r;
        synchronized (this) {
            r = recording;
            recording = null;
            chat = null;
        }
        if (r != null) changed.run();
        return r;
    }
}
