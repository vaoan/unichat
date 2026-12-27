package app.unichat.ui.timeline;

import app.unichat.api.Forwards;
import app.unichat.support.I18n;
import app.unichat.ui.FxCoalescer;
import app.unichat.ui.Icons;
import app.unichat.ui.Nodes;
import app.unichat.ui.TaskBar;
import javafx.scene.control.Button;
import org.jspecify.annotations.Nullable;

/**
 * On top of the window while messages are forwarded, like the upload bar: to which chats, how far, which message goes
 * now, and a way to stop what's left. It draws the core's forward ({@link Forwards#going}), which is the session's: a
 * bar built again (the window let go while closed) follows it on, or still says what failed; one where all went goes
 * by itself a few seconds after, one where some failed stays until closed.
 */
public final class ForwardBar extends TaskBar {
    private final Forwards forwards;
    private final Button stop;
    private final Button close;
    private final FxCoalescer redraw = new FxCoalescer(this::refresh);
    private @Nullable String chatId;

    public ForwardBar(Forwards forwards, java.util.function.Consumer<String> openChat) {
        super("forward-bar");
        this.forwards = forwards;
        lead.getChildren().setAll(Icons.icon(Icons.FORWARD, 20));
        where.setOnAction(e -> {
            if (chatId != null) openChat.accept(chatId);
        });
        stop = Icons.iconButton(Icons.CLOSE, I18n.t("forwardBar.stop"), forwards::stopGoing);
        close = Icons.iconButton(Icons.CLOSE, I18n.t("forwardBar.close"), forwards::closeGoing);
        actions(stop, close);
        Nodes.show(this, false);
        forwards.onChanged(redraw::request);
        refresh();
    }

    /** The bar let go with its window: the forward goes on (a bar built again follows it), no longer telling this one. */
    public void dispose() {
        app.unichat.ui.LetGo.quietly("The forwards' bar", () -> forwards.onChanged(null));
    }

    private void refresh() {
        Forwards.Going g = forwards.going();
        Nodes.show(this, g.shown());
        if (!g.shown()) return;
        bar.setProgress(g.progress());
        big.setText(g.count());
        Nodes.show(stop, g.stoppable());
        Nodes.show(close, !g.stoppable());
        chatId = g.whereChat();
        where.setText(g.where());
        what.setText(g.what());
        detail.setText(g.detail());
        stage.setText("");
        lead.getChildren().setAll(Icons.icon(switch (g.icon()) {
            case "check" -> Icons.CHECK;
            case "error" -> Icons.ERROR;
            default -> Icons.FORWARD;
        }, g.stoppable() ? 20 : 22));
        tidy();
        bar.setAccessibleText(g.a11y());
    }
}
