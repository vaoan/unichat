package app.unichat.ui;

import app.unichat.api.Bars;
import app.unichat.ui.chats.AccountAlertBar;
import javafx.application.Platform;
import javafx.scene.control.Label;
import javafx.stage.Stage;

import java.util.function.Consumer;

/**
 * What the core says around the list ({@link Bars}), drawn: the banner and the task bars on top, the accounts that need a
 * hand and a newer Unichat at the list's foot. Drawn again at each change the core tells, once the window shows (nothing is built while
 * it's hidden: {@link #catchUp}).
 */
final class BarsView {
    private final Bars bars;
    private final Stage stage;
    private final Label banner = new Label();
    private final AccountAlertBar alerts;
    private final UpdateBar update;
    private final TaskBars tasks;
    private final FxCoalescer redraw = new FxCoalescer(this::redraw);
    private boolean stale;

    /**
     * {@code openLink}: an update's page; {@code toast}: each toast the core says to this window, on the FX thread. An
     * alert's fix is told to the core, which puts the account's sign-in over the window. {@code openChat}: a task's chat,
     * asked of the core; {@code say}: what the core refused of a task's button.
     */
    BarsView(Bars bars, Stage stage, Consumer<String> openLink, Consumer<Bars.Toast> toast, Consumer<String> openChat, Consumer<String> say) {
        this.bars = bars;
        this.stage = stage;
        tasks = new TaskBars(bars, openChat, say);
        alerts = new AccountAlertBar(bars::fixAlert, bars::dismissAlert);
        update = new UpdateBar(bars::dismissUpdate, openLink);
        banner.getStyleClass().add("connection-banner");
        banner.setMaxWidth(Double.MAX_VALUE);
        Nodes.show(banner, false);
        bars.onChanged(redraw::request);
        draw();
        bars.onToast(t -> Platform.runLater(() -> toast.accept(t))); // the preferences' warning first, if there is one
    }

    Label banner() { return banner; }

    AccountAlertBar alerts() { return alerts; }

    UpdateBar update() { return update; }

    /** The task bar of the core's line {@code id}. */
    TaskBar task(String id) { return tasks.bar(id); }

    private void redraw() {
        if (stage.isShowing()) draw();
        else stale = true;
    }

    /** The window shows again: what changed while it was hidden is drawn now. */
    void catchUp() {
        if (!stale) return;
        stale = false;
        draw();
    }

    private void draw() {
        Bars.Banner b = bars.banner();
        banner.setText(b == null ? null : b.text());
        Nodes.style(banner, "error", b != null && b.error());
        Nodes.show(banner, b != null);
        alerts.show(bars.alerts());
        update.show(bars.update());
        tasks.draw(bars.tasks());
    }

    /** The view goes: the core tells it nothing more. A core already gone (its window ending after it) has nothing to stop. */
    void dispose() {
        LetGo.quietly("The bars", () -> {
            bars.onChanged(null);
            bars.onToast(null);
        });
    }
}
