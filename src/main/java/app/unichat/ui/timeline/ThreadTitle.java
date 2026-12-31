package app.unichat.ui.timeline;

import app.unichat.api.Timeline;
import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.support.Drawing;
import app.unichat.ui.FxAsk;
import app.unichat.ui.Nodes;
import app.unichat.ui.Theme;
import app.unichat.ui.chats.Avatar;
import javafx.geometry.Pos;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/** The open chat's header without its buttons: its picture, its name, the server a channel belongs to, and what's under. */
final class ThreadTitle {
    private final ChatService svc;
    private final Timeline timeline;
    private final Avatar avatar = new Avatar(34);
    private final Label title = new Label();
    private final Label subtitle = new Label();
    /** The server a channel belongs to ("Servidor Unichat ›"): opens its channels in the list. */
    private final Hyperlink serverLink = new Hyperlink();

    ThreadTitle(ChatService svc, Timeline timeline) {
        this.svc = svc;
        this.timeline = timeline;
    }

    /**
     * The header's row, with {@code buttons} at its end: a click on the names calls {@code toggleInfo}, one on the
     * server's name {@code showServer} with its id.
     */
    HBox row(HBox buttons, Runnable toggleInfo, Consumer<String> showServer) {
        title.getStyleClass().add("thread-title");
        subtitle.getStyleClass().add("thread-subtitle");
        serverLink.getStyleClass().add("thread-server");
        Nodes.show(serverLink, false);
        // Its own click: the title area underneath toggles the info panel.
        serverLink.addEventHandler(javafx.scene.input.MouseEvent.MOUSE_CLICKED, javafx.event.Event::consume);
        serverLink.setOnAction(e -> {
            if (serverLink.getUserData() instanceof String id) showServer.accept(id);
        });
        HBox subtitleRow = new HBox(4, serverLink, subtitle);
        subtitleRow.setAlignment(Pos.CENTER_LEFT);
        subtitle.setMinWidth(0);
        VBox titles = new VBox(1, title, subtitleRow);
        titles.setAlignment(Pos.CENTER_LEFT);
        HBox.setHgrow(titles, Priority.ALWAYS);
        titles.setMinWidth(0);
        HBox row = new HBox(10, avatar, titles, buttons);
        row.getStyleClass().add("thread-header");
        row.setAlignment(Pos.CENTER_LEFT);
        titles.setOnMouseClicked(e -> toggleInfo.run());
        return row;
    }

    /** The chat shown now. */
    private @Nullable String shown;
    /** How many headers were asked for: only the last one's answer is drawn (an older one may come after it). */
    private long asks;

    /**
     * Shows {@code c}: its picture and network at once, and what the core says its header says when it answers, asked
     * off the UI thread (a core slow to answer froze the window here, 2026-12-30). Meanwhile a chat newly shown has its
     * own name; the same chat keeps what it showed.
     */
    void show(Chat c) {
        boolean another = !c.id().equals(shown);
        shown = c.id();
        long ask = ++asks;
        Drawing.run(() -> {
            avatar.set(c.title(), c.id(), c.avatarUrl(), svc);
            avatar.setNetwork(c.network(), Theme.networkBadges()); // the core's look, held
            if (another) draw(new Timeline.Header(c.title(), "", "", null, "", ""));
        });
        FxAsk.then(() -> java.util.Optional.ofNullable(timeline.header(c.id())), h -> {
            if (ask != asks) return; // asked again meanwhile, this chat or another
            // Gone from the core meanwhile: its own name, never the chat shown before.
            Drawing.run(() -> draw(h.orElse(new Timeline.Header(c.title(), "", "", null, "", ""))));
        }, e -> System.err.println("The open chat's header wasn't had from the core: " + e));
    }

    private void draw(Timeline.Header h) {
        title.setText(h.title());
        String server = h.serverId();
        Nodes.show(serverLink, server != null);
        if (server != null) {
            serverLink.setText(h.serverLink());
            serverLink.setUserData(server);
            serverLink.setAccessibleText(h.serverA11y());
            serverLink.setTooltip(new javafx.scene.control.Tooltip(h.serverA11y()));
        }
        subtitle.setText(h.subtitle());
    }
}
