package app.unichat.ui.chats;

import app.unichat.support.Formats;
import app.unichat.ui.NetworkIcons;
import app.unichat.ui.media.ImageCache;
import app.unichat.model.Network;
import app.unichat.service.MediaSource;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.StackPane;
import javafx.scene.shape.Circle;
import org.jspecify.annotations.Nullable;

/** Round avatar: image if available, otherwise colored initials; optional network badge bottom-right. */
public final class Avatar extends StackPane {
    private final double size;
    private final Label initials = new Label();
    private final ImageView image = new ImageView();
    private final Label badge = new Label();
    private @Nullable Network shownNetwork;
    private final java.util.Map<Network, javafx.scene.Node> glyphs = new java.util.EnumMap<>(Network.class);
    private @Nullable String loadedUrl;

    public Avatar(double size) {
        this.size = size;
        getStyleClass().add("avatar");
        setMinSize(size, size);
        setPrefSize(size, size);
        setMaxSize(size, size);
        initials.getStyleClass().add("avatar-initials");
        initials.setStyle("-fx-font-size: " + Math.round(size * 0.38) + "px;");
        initials.setMinSize(size, size);
        initials.setMaxSize(size, size);
        initials.setAlignment(Pos.CENTER);
        image.setFitWidth(size);
        image.setFitHeight(size);
        image.setPreserveRatio(false);
        image.setClip(new Circle(size / 2, size / 2, size / 2));
        image.setVisible(false);
        double b = Math.max(14, Math.round(size * 0.38));
        badge.getStyleClass().add("network-badge");
        badge.setMinSize(b, b);
        badge.setMaxSize(b, b);
        badge.setAlignment(Pos.CENTER);
        badge.setStyle("-fx-font-size: " + Math.round(b * 0.55) + "px;");
        badge.setVisible(false);
        setAlignment(badge, Pos.BOTTOM_RIGHT);
        badge.setTranslateX(b * 0.2);
        badge.setTranslateY(b * 0.2);
        getChildren().addAll(initials, image, badge);
    }

    /** Shows {@code name}'s initials and loads {@code url} through the service (may be null). */
    public void set(String name, @Nullable String key, @Nullable String url, MediaSource service) {
        show(Formats.initials(name), Formats.color(key == null ? name : key), url, service);
    }

    /** Shows the picture the core drew for a row: its initials and colour, its photo loaded through the service, its network. */
    public void show(app.unichat.api.ChatList.Picture p, MediaSource service) {
        show(p.initials(), p.color(), p.url(), service);
        setNetwork(p.network(), true);
    }

    private void show(String letters, String color, @Nullable String url, MediaSource service) {
        initials.setText(letters);
        initials.setStyle("-fx-font-size: " + Math.round(size * 0.38) + "px; -fx-background-color: " + color + ";");
        if (url == null) {
            loadedUrl = null;
            image.setImage(null);
            image.setVisible(false);
            return;
        }
        if (url.equals(loadedUrl)) return;
        loadedUrl = url;
        ImageCache.Tier tier = ImageCache.Tier.forSize(size);
        Image cached = ImageCache.get(url, tier);
        if (cached == null) cached = ImageCache.any(url); // the other tier's picture meanwhile: never the initials
        if (cached != null) {
            image.setImage(cached);
            image.setVisible(true);
            if (ImageCache.get(url, tier) != null) return;
        } else {
            image.setVisible(false);
        }
        var _ = ImageCache.load(url, service, tier).thenAccept(img -> {
            if (img == null) return; // no photo available: keep what shows (the initials, or the other tier's)
            Platform.runLater(() -> {
                if (!url.equals(loadedUrl)) return;
                image.setImage(img);
                image.setVisible(true);
            });
        });
    }

    public void setNetwork(@Nullable Network network, boolean visible) {
        if (network == null || !visible) {
            badge.setVisible(false);
            return;
        }
        // Rows are drawn again on every change to the list, and a list cell passes through other chats while it updates:
        // each network's icon is built once per avatar and kept, so drawing the same network again paints nothing new.
        if (network == shownNetwork && badge.isVisible()) return;
        shownNetwork = network;
        double b = badge.getMinWidth();
        if (NetworkIcons.path(network) != null) {
            badge.setText("");
            badge.setGraphic(glyphs.computeIfAbsent(network, n -> NetworkIcons.glyph(n, b)));
        } else {
            badge.setGraphic(null);
            badge.setText(network.badgeLetter());
        }
        badge.setAccessibleText(network.displayName());
        badge.setStyle(badge.getStyle().replaceAll("-fx-background-color:[^;]*;", "")
                + "-fx-background-color: " + network.color() + ";");
        badge.setVisible(true);
    }
}
