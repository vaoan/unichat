package app.unichat.ui.media;

import app.unichat.Present;
import app.unichat.ui.FxWait;
import javafx.scene.Node;
import javafx.scene.control.Slider;
import org.jspecify.annotations.Nullable;

/** A slider as a person takes it: by its thumb, dragged along its own track (the pointer never past the screen's edge). */
public final class Sliders {
    private Sliders() {}

    /** {@code slider}'s thumb: what a person drags. */
    public static Node thumb(Slider slider) throws InterruptedException {
        return Present.of(FxWait.<@Nullable Node, RuntimeException>fx(() -> slider.lookup(".thumb")));
    }

    /** How far the thumb is from the slider's left edge: a drag by minus this takes it to the start. */
    public static double fromStart(Slider slider) throws InterruptedException {
        Node thumb = thumb(slider);
        return FxWait.fx(() -> slider.screenToLocal(thumb.localToScreen(thumb.getBoundsInLocal())).getCenterX());
    }
}
