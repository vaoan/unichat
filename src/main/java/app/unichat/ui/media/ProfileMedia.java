package app.unichat.ui.media;

import app.unichat.api.Timeline;
import app.unichat.api.Timeline.SharedItem;
import app.unichat.api.Timeline.SharedView;
import app.unichat.api.Timeline.Shelf;
import app.unichat.api.Timeline.ShelfKind;
import app.unichat.ui.Browser;
import app.unichat.ui.Icons;
import app.unichat.ui.chats.ChatMenus;
import app.unichat.ui.timeline.RichText;
import app.unichat.model.Chat;
import app.unichat.model.Message;
import app.unichat.model.MessageType;
import app.unichat.service.ChatService;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * The profile's "Multimedia": what was shared in the chat, by kind in tabs (photos, videos, audio, links, files), newest
 * first. Photos keep their shape (shown whole in their square, never stretched). A chat can hide it (its options).
 */
public final class ProfileMedia {
    private static final int TILE = 84;

    private final ChatService svc;
    private final Supplier<@Nullable Window> window;
    private final Consumer<String> toast;
    /** The tab open, kept while the profile is drawn again (it is on every message). */
    private ShelfKind open = ShelfKind.PHOTOS;
    /** The window's open chat in the core: what was shared, as it says. Null until given: nothing shown. */
    private @Nullable Timeline timeline;
    private Consumer<Message> jump = m -> { };
    /** The window's player (one at a time); null until given: an audio then opens like a file. */
    private @Nullable AudioPlayback audio;
    private @Nullable Chat shownChat;

    public ProfileMedia(ChatService svc, Supplier<@Nullable Window> window, Consumer<String> toast) {
        this.svc = svc;
        this.window = window;
        this.toast = toast;
    }

    /** The core's open chat for this window, from now. */
    public void setTimeline(Timeline t) { this.timeline = t; }

    /** "Ir al mensaje": shows in the chat the message a thing was shared in. */
    public void setOnJump(Consumer<Message> onJump) {
        this.jump = onJump;
    }

    /** What the core says was shared in {@code c}: no shelves when nothing was, or the chat hides it. */
    private SharedView view(Chat c) {
        Timeline t = timeline;
        return t == null ? new SharedView(List.of()) : t.shared(c.id());
    }

    /** The section for {@code c}; nothing when nothing was shared or the chat hides it. */
    public List<Node> section(Chat c) {
        shownChat = c;
        SharedView shared = view(c);
        if (shared.shelves().isEmpty()) return List.of();
        if (shared.shelves().stream().noneMatch(s -> s.kind() == open)) open = shared.shelves().getFirst().kind();
        Map<String, Message> byId = new HashMap<>();
        for (Message m : svc.messages(c.id())) byId.put(m.id(), m);
        VBox body = new VBox(8);
        Label name = new Label();
        name.getStyleClass().add("media-shelf-title");
        ToggleGroup group = new ToggleGroup();
        HBox tabs = new HBox();
        tabs.getStyleClass().add("media-tabs");
        Runnable show = () -> {
            Shelf now = shared.shelves().stream().filter(s -> s.kind() == open).findFirst().orElseThrow();
            name.setText(now.label());
            body.getChildren().setAll(name, shelf(now, byId));
        };
        for (Shelf s : shared.shelves()) {
            tabs.getChildren().add(tab(s, group, () -> {
                open = s.kind();
                show.run();
            }));
        }
        show.run();
        return List.of(tabs, body);
    }

    /**
     * One segment of the bar: the kind's icon and how many, filling its share of the width. The name is in the tooltip,
     * for screen readers and above what's shown: at 160 % text four names don't fit the side panel side by side.
     */
    private ToggleButton tab(Shelf shelf, ToggleGroup group, Runnable action) {
        String label = shelf.label();
        ToggleButton b = new ToggleButton(Integer.toString(shelf.count()), Icons.icon(switch (shelf.kind()) {
            case PHOTOS -> Icons.IMAGE;
            case VIDEOS -> Icons.PLAY;
            case AUDIOS -> Icons.MIC;
            case LINKS -> Icons.EXTERNAL;
            case FILES -> Icons.FILE;
        }, 18));
        b.getStyleClass().add("media-tab");
        b.setToggleGroup(group);
        b.setSelected(shelf.kind() == open);
        // Equal shares of the bar, the icon over its count: side by side, five of them crowded into uneven pieces.
        b.setContentDisplay(javafx.scene.control.ContentDisplay.TOP);
        b.setPrefWidth(0);
        b.setMinWidth(0);
        b.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(b, javafx.scene.layout.Priority.ALWAYS);
        b.setTooltip(new javafx.scene.control.Tooltip(label));
        b.setAccessibleText(label);
        b.setOnAction(e -> {
            if (!b.isSelected()) b.setSelected(true); // a tab stays chosen: clicking it again changes nothing
            action.run();
        });
        return b;
    }

    /** What the profile compares to know it must be drawn again: what the core says each tab would show. */
    public String shown(Chat c) {
        return view(c).toString();
    }

    /** A shelf's things, each drawn with its message ({@code byId}); one whose message went is left out. */
    private Node shelf(Shelf s, Map<String, Message> byId) {
        List<SharedItem> items = s.items().stream().filter(i -> byId.containsKey(i.messageId())).toList();
        return switch (s.kind()) {
            case PHOTOS -> grid(items, i -> photo(i, at(byId, i)));
            case VIDEOS -> grid(items, i -> video(i, at(byId, i)));
            case AUDIOS -> rows(items, i -> audio(i, at(byId, i)));
            case LINKS -> rows(items, i -> link(i, at(byId, i)));
            case FILES -> rows(items, i -> file(i, at(byId, i)));
        };
    }

    private static Message at(Map<String, Message> byId, SharedItem i) {
        return java.util.Objects.requireNonNull(byId.get(i.messageId()), "items without their message are left out");
    }

    private static <T> Node grid(List<T> items, java.util.function.Function<T, Node> tile) {
        FlowPane grid = new FlowPane(4, 4);
        for (T i : items) grid.getChildren().add(tile.apply(i));
        return grid;
    }

    private static <T> Node rows(List<T> items, java.util.function.Function<T, Node> row) {
        VBox list = new VBox(6);
        for (T i : items) list.getChildren().add(row.apply(i));
        return list;
    }

    /** Whole, in its square: its own shape kept. */
    private Node photo(SharedItem i, Message m) {
        ImageView v = new ImageView();
        v.getStyleClass().add("media-thumb");
        load(v, i.url());
        return goesToItsMessage(MediaTile.of(v, TILE, TILE, "media-thumb-tile", I18n.t("media.imageOpen"), true, () -> {
            Window owner = window.get();
            if (owner != null) Gallery.open(owner, svc, timeline, m, toast);
        }), m);
    }

    /** A tile opens what it shows; its menu (right click, the menu key) goes to the message instead. */
    private Node goesToItsMessage(javafx.scene.layout.StackPane tile, Message m) {
        javafx.scene.control.Tooltip.install(tile, new javafx.scene.control.Tooltip(I18n.t("info.mediaTileHelp")));
        tile.setAccessibleHelp(I18n.t("info.mediaTileHelp"));
        tile.setOnContextMenuRequested(e -> {
            javafx.scene.control.ContextMenu menu = new javafx.scene.control.ContextMenu(
                    ChatMenus.item(I18n.t("info.goToMessage"), () -> jump.accept(m)));
            menu.show(tile, e.getScreenX(), e.getScreenY());
            e.consume();
        });
        return tile;
    }

    /** The row's own "Ir al mensaje" button, at its end. */
    private Node withJump(Node row, Message m) {
        Button go = Icons.iconButton(Icons.CHAT, I18n.t("info.goToMessage"), () -> jump.accept(m));
        HBox.setHgrow(row, javafx.scene.layout.Priority.ALWAYS);
        if (row instanceof javafx.scene.layout.Region r) r.setMaxWidth(Double.MAX_VALUE);
        HBox line = new HBox(4, row, go);
        line.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        return line;
    }

    /** The picture the sender attached, else a play sign; opens the player. */
    private Node video(SharedItem i, Message m) {
        ImageView v = new ImageView();
        v.getStyleClass().add("media-thumb");
        if (!i.url().isEmpty()) load(v, i.url());
        javafx.scene.layout.StackPane tile = MediaTile.of(v, TILE, TILE, "media-thumb-tile", I18n.t("media.videoOpen"), true, () -> {
            Window owner = window.get();
            if (owner != null) MediaOpening.video(owner, svc, m, I18n.t("video.title"), audio, toast);
        });
        tile.getChildren().add(Icons.icon(Icons.PLAY, 22));
        return goesToItsMessage(tile, m);
    }

    private Node link(SharedItem i, Message m) {
        Hyperlink h = RichText.link(i.title(), i.url(), Browser::open, 300);
        Label meta = new Label(i.detail());
        meta.getStyleClass().add("settings-help");
        VBox row = new VBox(1, h, meta);
        row.getStyleClass().add("profile-link");
        return withJump(row, m);
    }

    /** The window's player, so an audio plays right here (and stops whatever else was playing). */
    public void setAudio(AudioPlayback audio) {
        this.audio = audio;
    }

    /** Who and when (and the name, for music), over its own player. */
    private Node audio(SharedItem i, Message m) {
        AudioPlayback player = audio;
        Chat chat = shownChat;
        if (player == null || chat == null) return file(i, m);
        Label meta = new Label(i.title() + " · " + i.detail());
        meta.getStyleClass().add("settings-help");
        AudioControls controls = new AudioControls(player, () -> m, () -> player.toggle(m, chat));
        controls.setMaxWidth(Double.MAX_VALUE);
        VBox row = new VBox(2, meta, controls);
        row.getStyleClass().add("profile-audio");
        return withJump(row, m);
    }

    /** Name, size, who and when; opens with the system's app. */
    private Node file(SharedItem i, Message m) {
        String name = i.title();
        Label meta = new Label(i.detail());
        meta.getStyleClass().add("settings-help");
        Label title = new Label(name);
        title.getStyleClass().add("profile-file-name");
        Button b = new Button(null, new HBox(10, Icons.icon(m.type() == MessageType.AUDIO ? Icons.MIC : Icons.FILE, 18), new VBox(1, title, meta)));
        b.getStyleClass().add("profile-file");
        b.setMaxWidth(Double.MAX_VALUE);
        b.setAccessibleText(name + ", " + meta.getText());
        b.setOnAction(e -> MediaOpening.file(svc, m, toast));
        return withJump(b, m);

    }

    private void load(ImageView v, @Nullable String url) {
        var _ = svc.media(url, TILE * 2, TILE * 2).thenAcceptAsync(p -> {
            try {
                Image img = AnimatedImage.still(p, TILE * 2, TILE * 2);
                Platform.runLater(() -> v.setImage(img));
            } catch (java.io.IOException e) {
                System.err.println("Could not decode a shared picture: " + e);
            }
        }, AnimatedImage.DECODER);
    }
}
