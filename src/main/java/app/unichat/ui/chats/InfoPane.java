package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.ui.Icons;
import app.unichat.ui.media.AudioPlayback;
import app.unichat.ui.media.MediaSaver;
import app.unichat.ui.media.MediaViewer;
import app.unichat.ui.media.ProfileMedia;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.jspecify.annotations.Nullable;
import app.unichat.ui.Nodes;

import java.util.List;
import java.util.function.Consumer;

/**
 * Collapsible right panel: chat identity, quick actions, members and shared media. What it says and offers is the core's
 * ({@link ChatList#info}): each action told back as the chat's menu's ({@link RowMenus#choose}).
 */
public final class InfoPane extends ScrollPane {
    private final ChatService svc;
    private final RowMenus menus;
    private final VBox box = new VBox(16);
    private final Runnable close;
    private final Consumer<String> toast;
    private final ProfileMedia media;
    private @Nullable Chat chat;
    /** What the panel was last built from ({@link #shown}): unchanged, it isn't built again. */
    private @Nullable String built;

    /** {@code timeline}: the window's open chat in the core (what was shared in it). */
    public InfoPane(ChatService svc, app.unichat.api.Timeline timeline, RowMenus menus, Runnable close, Consumer<String> toast) {
        this.media = new ProfileMedia(svc, timeline, () -> Nodes.window(this), toast);
        this.svc = svc;
        this.menus = menus;
        this.close = close;
        this.toast = toast;
        getStyleClass().add("info-pane");
        setFitToWidth(true);
        setHbarPolicy(ScrollBarPolicy.NEVER);
        box.getStyleClass().add("info-content");
        setContent(box);
        setPrefWidth(300);
        setMinWidth(260);
    }

    public void show(Chat c) {
        chat = c;
        refresh();
    }

    /**
     * Builds the panel again only when something on it changed: the window calls this on every new message and list
     * change, and building it anew blanked the photo and the pictures until they loaded again (a flash each time).
     */
    public void refresh() {
        Chat c = chat;
        ChatList.Info info = c == null ? null : menus.list().info(c.id());
        String now = c == null || info == null ? null : shown(c, info);
        if (now != null && now.equals(built)) return;
        built = now;
        box.getChildren().clear();
        if (c == null || info == null) return;

        Button x = Icons.iconButton(Icons.CLOSE, I18n.t("info.close"), close);
        Region grow = new Region();
        HBox.setHgrow(grow, Priority.ALWAYS);
        Label head = new Label(I18n.t("info.heading"));
        head.getStyleClass().add("info-heading");
        HBox top = new HBox(head, grow, x);
        top.setAlignment(Pos.CENTER_LEFT);

        Avatar a = new Avatar(84);
        a.set(c.title(), c.id(), c.avatarUrl(), svc);
        a.setNetwork(c.network(), true);
        enlargeable(a, c.avatarUrl(), c.title());
        Label title = new Label(c.title());
        title.getStyleClass().add("info-title");
        title.setWrapText(true);
        Label net = new Label(info.subtitle());
        net.getStyleClass().add("info-subtitle");
        VBox ident = new VBox(8, a, title, net);
        ident.setAlignment(Pos.CENTER);
        String about = c.topic();
        if (about != null && !about.isBlank()) {
            Label topic = new Label(about);
            topic.setWrapText(true);
            topic.getStyleClass().add("info-topic");
            ident.getChildren().add(topic);
        }

        // Round icons (their names in a tooltip and for screen readers): all in a row when they fit, else three and
        // three (ActionGrid decides from the width it gets).
        ActionGrid actions = new ActionGrid(8);
        for (ChatList.Action each : info.actions()) actions.getChildren().add(action(c.id(), each));
        box.getChildren().addAll(top, ident, actions);

        if (!info.reminder().isEmpty()) {
            Label rem = new Label(info.reminder());
            rem.getStyleClass().add("info-reminder");
            box.getChildren().add(rem);
        }

        List<Node> shared = media.section(c);
        if (!shared.isEmpty()) {
            box.getChildren().add(section(I18n.t("info.mediaTitle")));
            box.getChildren().addAll(shared);
        }

        if (!info.membersTitle().isEmpty()) {
            box.getChildren().add(section(info.membersTitle()));
            VBox people = new VBox(2);
            for (ChatList.Person m : info.members()) {
                Avatar pa = new Avatar(30);
                pa.set(m.name(), m.id(), m.avatarUrl(), svc);
                enlargeable(pa, m.avatarUrl(), m.name());
                Label n = new Label(m.shown());
                n.getStyleClass().add("member-name");
                HBox row = new HBox(10, pa, n);
                row.setAlignment(Pos.CENTER_LEFT);
                row.getStyleClass().add("member-row");
                people.getChildren().add(row);
            }
            box.getChildren().add(people);
        }
    }

    /** Everything the panel draws from {@code c} and the core's {@code info}, as one string to compare. */
    private String shown(Chat c, ChatList.Info info) {
        return c.id() + '|' + c.title() + '|' + c.avatarUrl() + '|' + c.network() + '|' + c.topic() + '|' + info
                + "|media " + media.shown(c);
    }

    /**
     * A photo opens large in the chat's photo viewer (same controls: zoom, turn, full screen, save), by click, Enter or
     * Space. Initials alone have nothing to show.
     */
    private void enlargeable(Avatar a, @Nullable String url, String name) {
        if (url == null || url.isBlank()) return;
        a.getStyleClass().add("avatar-enlargeable");
        a.setCursor(javafx.scene.Cursor.HAND);
        a.setFocusTraversable(true);
        a.setAccessibleRole(javafx.scene.AccessibleRole.BUTTON);
        a.setAccessibleText(I18n.t("info.avatarOpen", name));
        Runnable open = () -> {
            javafx.stage.Window owner = Nodes.window(this);
            if (owner == null) return; // not on screen: nothing to open it over
            MediaViewer.show(owner, svc.media(url, 0, 0), name, () -> MediaSaver.save(owner, svc, url, name, toast));
        };
        a.setOnMouseClicked(e -> {
            if (e.getButton() == javafx.scene.input.MouseButton.PRIMARY) open.run();
        });
        a.setOnKeyPressed(e -> {
            if (e.getCode() == javafx.scene.input.KeyCode.ENTER || e.getCode() == javafx.scene.input.KeyCode.SPACE) {
                open.run();
                e.consume();
            }
        });
    }

    private Node section(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("info-section");
        return l;
    }

    /** A round icon, as the core words it (its tooltip and accessible text) and ticks it while on; pressed, told back. */
    private Node action(String chatId, ChatList.Action a) {
        Button b = new Button(null, Icons.icon(icon(a.icon()), 18));
        b.getStyleClass().add("info-action");
        if (a.item().check() == app.unichat.api.MenuItem.Check.ON) b.getStyleClass().add("active");
        b.setDisable(!a.item().enabled());
        b.setOnAction(e -> menus.choose(chatId, a.item(), b::requestFocus));
        b.setTooltip(new javafx.scene.control.Tooltip(a.item().label()));
        b.setAccessibleText(a.item().label());
        return b;
    }

    /** The picture of what leads an action, by the core's name for it. */
    static String icon(String name) {
        return switch (name) {
            case "mute" -> Icons.BELL_OFF;
            case "favorite" -> Icons.STAR;
            case "pin" -> Icons.PIN;
            case "archive" -> Icons.ARCHIVE;
            case "lowPriority" -> Icons.LOW;
            default -> Icons.SETTINGS; // the chat's options, and any the core adds later
        };
    }

    /** The window's player: the profile's audio plays right there. */
    public void setAudio(AudioPlayback audio) {
        media.setAudio(audio);
    }

    /** "Ir al mensaje" from the media: shows the message where it was shared. */
    public void setOnJump(Consumer<Message> r) {
        media.setOnJump(r);
    }

}
