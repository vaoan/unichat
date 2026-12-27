package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;
import app.unichat.support.I18n;
import app.unichat.ui.Icons;
import app.unichat.ui.WorkingLine;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import org.jspecify.annotations.Nullable;

/**
 * Recording a voice note from the composer, as this window draws the core's: the microphone button, the bar that takes
 * the text box's place while the core records, and the line that says the note is being prepared. Recording, the
 * shortest note, cleaning it up and sending it are the core's ({@link MessageBox#record}).
 */
final class VoiceRecording {
    /** What a recording needs from the message box it replaces. */
    interface Box {
        /** The open chat; null with none. */
        @Nullable String chatId();

        void focus();

        /** Shows {@code bar} where the text box is; null puts the text box back. */
        void showInstead(@Nullable Node bar);
    }

    private final MessageBox box;
    private final Box shown;
    private final Button mic;
    /** "Preparing the voice note… 3 s": cleaning it up takes seconds, and before it's sent nothing else shows. */
    private final WorkingLine preparing = new WorkingLine();
    private boolean preparingShown;
    private @Nullable VoiceBar voiceBar;
    private Runnable beforeRecording = () -> { };

    VoiceRecording(MessageBox box, Box shown) {
        this.box = box;
        this.shown = shown;
        mic = Icons.iconButton(Icons.MIC, I18n.t("composer.record"), this::start);
        mic.getStyleClass().add("mic-button");
    }

    /** The microphone, beside the text box. */
    Button button() { return mic; }

    /** "Preparing the voice note…", above the box. */
    Node status() { return preparing.node(); }

    /** While the bar is there, the box takes no text. */
    boolean recording() { return voiceBar != null; }

    /** Runs before a recording starts: what's playing shouldn't end up in it. */
    void setBeforeRecording(Runnable r) { beforeRecording = r; }

    /** Draws the core's view: its bar while it records, and the line while a note is prepared. */
    void draw(MessageBox.BoxView view) {
        if (view.recording() && voiceBar == null) {
            VoiceBar bar = new VoiceBar(box::voice, box::discardVoice, this::send);
            voiceBar = bar;
            shown.showInstead(bar);
            bar.focusSend();
        } else if (!view.recording() && voiceBar != null) {
            voiceBar = null;
            shown.showInstead(null);
            shown.focus();
        }
        boolean prep = view.statuses().stream().anyMatch(st -> st.id().equals("voice"));
        if (prep && !preparingShown) {
            view.statuses().stream().filter(st -> st.id().equals("voice")).findFirst().ifPresent(st -> preparing.start(st.text()));
        } else if (!prep && preparingShown) {
            preparing.stop();
        }
        preparingShown = prep;
    }

    private void start() {
        String chat = shown.chatId();
        if (chat == null) return;
        beforeRecording.run();
        mic.setDisable(true); // opening the microphone can wait for the system's question
        var _ = box.record(chat).whenComplete((v, e) -> Platform.runLater(() -> mic.setDisable(false)));
    }

    private void send() {
        String chat = shown.chatId();
        if (chat != null) box.sendVoice(chat);
    }
}
