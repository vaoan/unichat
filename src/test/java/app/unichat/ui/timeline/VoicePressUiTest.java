package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.api.VoiceNotes;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.voice.PcmSource;
import app.unichat.voice.Recordings;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Semaphore;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The microphone and the recording's bar, pressed with the pointer and Esc: a note goes, or none does. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class VoicePressUiTest {
    private static final int RATE = 48_000;
    /** What the recorder asks for in each read: 1/25 s. */
    private static final long READ_MS = 40;

    private @Nullable PersonWindow window;
    private @Nullable VoiceNotes was;
    /** Reads the mic may answer; it hands over only what the test gave it ({@link #speak}), then waits for more. */
    private final Semaphore reads = new Semaphore(0);
    private volatile CountDownLatch heard = new CountDownLatch(0);

    /** Sound in place of the microphone, only as much as the test hands it. */
    private final class Mic implements PcmSource {
        private volatile boolean closed;

        @Override public int rate() { return RATE; }

        @Override
        public int read(short[] into) throws IOException {
            try {
                reads.acquire();
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            if (closed) return -1;
            for (int i = 0; i < into.length; i++) into[i] = (short) (i % 2 == 0 ? 8_000 : -8_000);
            heard.countDown();
            return into.length;
        }

        @Override
        public void close() {
            closed = true;
            reads.release();
        }
    }

    @BeforeEach
    void open() throws Exception {
        app.unichat.voice.VoiceEnhancer.setEnabled(false); // its own test covers it; nothing to download here
        was = Core.voice();
        Core.use(new Recordings(Mic::new));
        window = PersonWindow.open();
    }

    @AfterEach
    void close() throws Exception {
        try {
            reads.release(1_000); // a recording still going ends
            if (window != null) window.close();
        } finally {
            if (was != null) Core.use(was);
        }
    }

    private PersonWindow w() {
        return Present.of(window);
    }

    private Person p() {
        return w().person;
    }

    /** Hands the recording {@code ms} of sound and waits until the recorder has it. */
    private void speak(long ms) throws InterruptedException {
        int n = (int) (ms / READ_MS);
        heard = new CountDownLatch(n);
        reads.release(n);
        heard.await();
    }

    /** The mic pressed: the bar takes the box's place. */
    private Node record() throws InterruptedException {
        Node mic = w().control(I18n.t("composer.record"));
        Person.reachable(mic);
        p().press(mic);
        return w().find(".voice-bar");
    }

    private boolean barShown() throws InterruptedException {
        return FxWait.fx(() -> w().view.lookup(".voice-bar") != null);
    }

    private List<Message> notes() {
        return w().svc.messages(PersonWindow.FAMILY).stream()
                .filter(m -> m.type() == MessageType.AUDIO && String.valueOf(m.fileName()).startsWith("voice-")).toList();
    }

    @Test
    @Covers({"timeline/VoiceRecording.java:VoiceRecording.composer.record", "timeline/VoiceBar.java:VoiceBar.voiceBar.send"})
    void theMicRecordsAndTheBarsSendSendsTheNote() throws Exception {
        record();
        speak(1200);
        Node send = w().control(I18n.t("voiceBar.send"));
        Person.reachable(send);
        p().press(send);
        FxWait.until("the voice note sent", () -> notes().size() == 1);
        FxWait.until("back to writing", () -> !barShown());
    }

    @Test
    @Covers({"timeline/VoiceBar.java:VoiceBar.voiceBar.discard", "key:DISCARD"})
    void theBinAndEscThrowTheRecordingAway() throws Exception {
        record();
        speak(300);
        Node bin = w().control(I18n.t("voiceBar.discard"));
        Person.reachable(bin);
        p().press(bin);
        FxWait.until("the bar goes", () -> !barShown());

        record();
        speak(300);
        FxWait.until("the bar's send has the keyboard", () -> w().stage.getScene().getFocusOwner() != null
                && w().view.lookup(".voice-bar") != null && isInBar(w().stage.getScene().getFocusOwner()));
        p().keys(KeyCode.ESCAPE);
        FxWait.until("Esc throws it away", () -> !barShown());
        FxWait.settled();
        assertTrue(notes().isEmpty(), "nothing was sent");
    }

    private static boolean isInBar(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (at instanceof VoiceBar) return true;
        return false;
    }
}
