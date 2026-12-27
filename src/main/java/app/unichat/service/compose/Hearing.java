package app.unichat.service.compose;

import app.unichat.api.Core;
import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.model.Message;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** What a draft hears of a chat's voice notes: those transcribed, and the ones it answers transcribed now. */
final class Hearing {
    /** Whisper's turn for the notes of one draft, all together: past it the draft goes with what's done. */
    static final Duration LONGEST = Duration.ofMinutes(3);

    private Hearing() {}

    /**
     * What the chat's voice notes say, by message id: those already transcribed, and {@code toHear} transcribed now (on
     * this computer). Blocking; one that fails or runs late is left out and appears as a mention.
     */
    static Map<String, String> heard(List<Message> chat, List<Message> toHear) {
        Transcription transcripts = Core.transcription();
        Map<String, String> out = new HashMap<>();
        for (Message m : chat) {
            if (m.mediaUrl() != null && transcripts.state(m.mediaUrl()) instanceof Transcript.Done d) out.put(m.id(), d.text());
        }
        long deadline = System.nanoTime() + LONGEST.toNanos();
        try {
            for (Message m : toHear) {
                if (out.containsKey(m.id())) continue;
                Duration left = Duration.ofNanos(deadline - System.nanoTime());
                if (left.isNegative()) break;
                String text = transcripts.await(Objects.requireNonNull(m.mediaUrl(), "voiceNotesToHear gives only notes with an address"), left);
                if (text != null) out.put(m.id(), text);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        return out;
    }

    /** The voice notes a draft of {@code chat} would answer, transcribed now, so asking for the draft doesn't wait. */
    static void ahead(List<Message> chat) {
        if (!Core.ai().enabled() || !Core.ai().hearVoiceNotes()) return;
        for (Message m : Core.assistant().voiceNotesToHear(chat, null)) {
            Core.transcription().requestAhead(Objects.requireNonNull(m.mediaUrl(), "voiceNotesToHear gives only notes with an address"));
        }
    }
}
