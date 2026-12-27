package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.MessageBox;
import app.unichat.api.Recording;
import app.unichat.model.VoiceNote;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import app.unichat.support.Later;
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
 * recording whose chat the window leaves (while it records, or while the mic still opens) is discarded, said. The core's
 * own timer looks at the recording, so it's the same whichever window draws it, or none; a note never outgrows
 * {@link Recording#LONGEST_MS}: it goes then, said, as the person sending it would (answering what they reply to).
 */
final class VoiceNoting {
    /** The shortest note that goes. */
    static final long MIN_MS = 700;
    /** Pure silence this long means the system gives nothing, not a quiet room. */
    static final long SILENT_MS = 2_500;
    /** How often the core looks at a recording (silence, its length). */
    static final long CHECK_MS = 250;
    /** The status line's id while a note is prepared. */
    static final String PREPARING = "voice";

    private final ChatService svc;
    private final Executor work;
    private final Consumer<String> say;
    private final Runnable changed;
    private final Supplier<Sending> sending;
    private final Later later;
    /** For a chat, what the note answers, and the box leaves its mode (as a sent text does). */
    private final java.util.function.Function<String, @Nullable String> answering;
    /**
     * The mic being opened (a token of its own: a newer ask, a discard or the window going drop it), the recording and
     * its chat, while one goes on; how many notes are being prepared. Guarded by this.
     */
    private @Nullable Object opening;
    private @Nullable Recording recording;
    private @Nullable String chat;
    private int preparing;

    VoiceNoting(ChatService svc, Executor work, Later later, Consumer<String> say, Runnable changed, Supplier<Sending> sending,
                java.util.function.Function<String, @Nullable String> answering) {
        this.svc = svc;
        this.answering = answering;
        this.later = later;
        this.work = work;
        this.say = say;
        this.changed = changed;
        this.sending = sending;
    }

    /** Opens the microphone and starts recording for {@code chatId}; done once it records, or it said why not. */
    CompletableFuture<Void> record(String chatId) {
        Object token = new Object();
        synchronized (this) {
            if (recording != null || opening != null) return CompletableFuture.completedFuture(null);
            opening = token;
            chat = chatId;
        }
        CompletableFuture<Void> done = new CompletableFuture<>();
        work.execute(() -> {
            try {
                Recording r = Core.voice().record();
                boolean dropped;
                synchronized (this) {
                    dropped = opening != token; // left, discarded or gone while the mic opened
                    if (!dropped) {
                        opening = null;
                        recording = r;
                    }
                }
                if (dropped) {
                    r.cancel();
                    return;
                }
                r.start();
                changed.run();
                later.after(CHECK_MS, () -> check(r));
            } catch (Exception e) {
                synchronized (this) {
                    if (opening == token) {
                        opening = null;
                        chat = null;
                    }
                }
                say.accept(e.getMessage() != null ? e.getMessage() : I18n.t("composer.micFailed"));
            } finally {
                done.complete(null);
            }
        });
        return done;
    }

    /** The core's look at {@code r} while it records: pure silence is given up, a note at its longest goes. */
    private void check(Recording r) {
        synchronized (this) {
            if (recording != r) return; // sent or discarded since
        }
        long ms = r.durationMs();
        if (ms >= SILENT_MS && !r.anySound()) {
            Recording gone = end(r); // only this one: another may have begun since the look
            if (gone != null) cancel(gone, I18n.t(Os.mac() ? "voiceBar.silentMac" : "voiceBar.silent"));
        } else if (ms >= Recording.LONGEST_MS) {
            if (send(r, null)) say.accept(I18n.t("composer.voiceLongest"));
        } else {
            later.after(CHECK_MS, () -> check(r));
        }
    }

    /** The recording as the bar draws it. */
    MessageBox.Voice voice() {
        Recording r;
        synchronized (this) {
            r = recording;
        }
        if (r == null) return new MessageBox.Voice(false, 0, 0, false);
        return new MessageBox.Voice(true, r.durationMs(), Math.min(1, r.level() * 2), r.anySound());
    }

    /** Whether it records for {@code chatId} (the bar shows in that chat only). */
    synchronized boolean recordingIn(@Nullable String chatId) {
        return recording != null && java.util.Objects.equals(chat, chatId);
    }

    /** Whether a note is being prepared to go (its status line shows). */
    synchronized boolean preparing() { return preparing > 0; }

    /** The window shows {@code chatId}: a recording of another chat is discarded, said. */
    void opened(@Nullable String chatId) {
        boolean other;
        synchronized (this) {
            other = (recording != null || opening != null) && !java.util.Objects.equals(chat, chatId);
        }
        if (other) discard(I18n.t("composer.recordingDiscarded"));
    }

    /** Ends the recording, leaving nothing behind; {@code message} says why (null: the person discarded it). */
    void discard(@Nullable String message) {
        boolean wasOpening;
        synchronized (this) {
            wasOpening = opening != null;
        }
        Recording r = end(null);
        if (r == null) {
            if (wasOpening && message != null) say.accept(message);
            return;
        }
        cancel(r, message);
    }

    private void cancel(Recording r, @Nullable String message) {
        work.execute(() -> {
            try {
                r.cancel();
            } catch (Exception e) {
                System.err.println("Could not discard a recording: " + e.getClass().getSimpleName());
            }
        });
        if (message != null) say.accept(message);
    }

    /**
     * Sends the recording for {@code chatId} (none for another chat), answering what the box replies to: dropped when
     * too short, cleaned up, then in its chat's turn.
     */
    void send(String chatId) {
        send(null, chatId);
    }

    /** {@link #send(String)}: of {@code only}, when given (another may have begun since), or for {@code forChat}; whether one went. */
    private boolean send(@Nullable Recording only, @Nullable String forChat) {
        String to;
        Recording r;
        synchronized (this) {
            to = chat;
            r = recording;
            if (r == null || to == null || (only != null && r != only) || (forChat != null && !forChat.equals(to))) return false;
            recording = null;
            chat = null;
            preparing++;
        }
        String reply = answering.apply(to);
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
        return true;
    }

    /** Ends the recording ({@code only} when given) and the mic still opening; the one ended. */
    private @Nullable Recording end(@Nullable Recording only) {
        Recording r;
        boolean wasOpening;
        synchronized (this) {
            if (only != null && recording != only) return null;
            r = recording;
            wasOpening = opening != null;
            opening = null; // the mic still opening is closed as it comes
            recording = null;
            chat = null;
        }
        if (r == null && wasOpening) changed.run();
        if (r != null) changed.run();
        return r;
    }
}
