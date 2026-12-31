package app.unichat.ui;

import app.unichat.api.Bars;
import javafx.scene.Parent;

import java.util.function.Consumer;

/** The update bar at the list's foot for a test of another package: drawing {@code line}, its two hands given. FX thread. */
public final class UpdateBars {
    private UpdateBars() {}

    public static Parent of(Runnable dismiss, Consumer<String> openLink, Bars.UpdateLine line) {
        UpdateBar bar = new UpdateBar(dismiss, openLink);
        bar.show(line);
        return bar;
    }
}
