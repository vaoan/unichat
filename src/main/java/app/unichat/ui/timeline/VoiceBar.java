package app.unichat.ui.timeline;

import app.unichat.api.MessageBox;

import app.unichat.ui.Showing;
import app.unichat.support.Formats;
import app.unichat.ui.Icons;
import app.unichat.support.I18n;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import app.unichat.api.KeyAction;
import app.unichat.api.KeyState;
import app.unichat.ui.Shortcuts;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.util.Duration;

import java.util.function.Supplier;

/**
 * Takes the composer's place while the core records: discard, time, loudness, send. Esc discards. It draws what the
 * core says of the recording ({@link MessageBox#voice}) ten times a second while it can be seen.
 */
final class VoiceBar extends HBox {
    private final Supplier<MessageBox.Voice> recorder;
    private final Timeline ticks;
    private final Label time = new Label("0:00");
    private final ProgressBar level = new ProgressBar(0);

    VoiceBar(Supplier<MessageBox.Voice> recorder, Runnable onDiscard, Runnable onSend) {
        super(8);
        this.recorder = recorder;
        getStyleClass().add("voice-bar");
        setAlignment(Pos.CENTER_LEFT);
        Button discard = Icons.iconButton(Icons.TRASH, I18n.t("voiceBar.discard"), onDiscard);
        Region dot = new Region();
        dot.getStyleClass().add("voice-dot");
        dot.setMinSize(10, 10);
        dot.setMaxSize(10, 10);
        time.getStyleClass().add("voice-time");
        time.setMinWidth(USE_PREF_SIZE);
        time.setAccessibleText(I18n.t("voiceBar.recording"));
        level.getStyleClass().add("voice-level");
        level.setMaxWidth(Double.MAX_VALUE);
        level.setAccessibleText(I18n.t("voiceBar.level"));
        setHgrow(level, Priority.ALWAYS);
        Button send = Icons.iconButton(Icons.SEND, I18n.t("voiceBar.send"), onSend);
        send.getStyleClass().add("send-button");
        getChildren().addAll(discard, dot, time, level, send);
        addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (Shortcuts.action(e, KeyState.of(KeyState.Zone.VOICE)) == KeyAction.DISCARD) {
                onDiscard.run();
                e.consume();
            }
        });
        ticks = new Timeline(new KeyFrame(Duration.millis(100), e -> tick()));
        ticks.setCycleCount(Timeline.INDEFINITE);
        Showing.whileShowing(this, ticks::play, ticks::stop);
    }

    void focusSend() { getChildren().get(getChildren().size() - 1).requestFocus(); }

    private void tick() {
        MessageBox.Voice v = recorder.get();
        if (!v.recording()) {
            ticks.stop(); // given up (pure silence) or ended: the core says it, and the box comes back
            return;
        }
        time.setText(Formats.clock(v.ms() / 1000.0));
        level.setProgress(v.level());
    }
}
