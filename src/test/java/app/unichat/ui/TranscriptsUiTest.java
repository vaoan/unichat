package app.unichat.ui;

import app.unichat.api.Core;
import app.unichat.api.Transcript;
import app.unichat.api.Transcription;
import app.unichat.model.MessageType;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import static app.unichat.ui.TimelineWindow.CHAT;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** A voice note's transcript comes from the core's {@link Transcription}: asked for by its link, shown once done. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class TranscriptsUiTest {
    private static final String NOTE = "demo://voice-note.ogg";

    /** Transcripts the test decides, telling the window as the core would. */
    private static final class Fake implements Transcription {
        final Map<String, Transcript> states = new ConcurrentHashMap<>();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        final List<String> requested = new CopyOnWriteArrayList<>();

        @Override public @Nullable Transcript state(@Nullable String mediaUrl) { return mediaUrl == null ? null : states.get(mediaUrl); }
        @Override public void addListener(Runnable l) { listeners.add(l); }
        @Override public void removeListener(Runnable l) { listeners.remove(l); }
        @Override public void request(String mediaUrl, Supplier<CompletableFuture<Path>> audio) { requested.add(mediaUrl); }
        @Override public void requestAhead(String mediaUrl, Supplier<CompletableFuture<Path>> audio) { request(mediaUrl, audio); }
        @Override public @Nullable String await(String mediaUrl, Supplier<CompletableFuture<Path>> audio, java.time.Duration timeout) { return null; }

        void becomes(Transcript t) {
            states.put(NOTE, t);
            listeners.forEach(Runnable::run);
        }
    }

    @Test
    void itsLinkAsksTheCoreAndTheTextShowsOnceDone() throws Exception {
        Fake fake = new Fake();
        Core.use(fake);
        TimelineWindow w = TimelineWindow.open(3);
        try {
            w.svc.receive(CHAT, m -> {
                m.setType(MessageType.AUDIO);
                m.setMediaUrl(NOTE);
                m.setMimeType("audio/ogg");
                m.setFileName("nota.ogg");
                m.setBody("nota.ogg");
                m.setFileSize(9000);
            });
            FxWait.until("the transcribe link", () -> w.flow().lookup(".transcript-action") != null);
            FxWait.onFx(() -> ((Hyperlink) w.flow().lookup(".transcript-action")).fire());
            assertEquals(List.of(NOTE), fake.requested, "the link asks the core");
            FxWait.onFx(() -> fake.becomes(new Transcript.Done("hola, ya llegué")));
            FxWait.until("the text under the note", () -> w.flow().lookup(".transcript") instanceof Label l && "hola, ya llegué".equals(l.getText()));
        } finally {
            w.close();
        }
    }
}
