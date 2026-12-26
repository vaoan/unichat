package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.ChatList.RailButton;
import app.unichat.api.ChatList.RailView;
import app.unichat.model.Network;
import app.unichat.ui.Icons;
import app.unichat.ui.NetworkIcons;
import app.unichat.ui.Nodes;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Arc;
import javafx.scene.shape.ArcType;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Narrow far-left column, as the core draws it ({@link ChatList#rail}): its places (the inbox, the folders, the archive,
 * dimmed), one button per network in use with its mark and unread badge, adding an account, and the settings' gear
 * with the cloud's round over it. Each button chosen is told to the core ({@code choose}); a network's menu (right
 * click, the menu key) is the core's ({@link RowMenus}). It keeps no rule of its own.
 */
public final class Rail extends VBox {
    /** The rail's side padding (css .rail): the networks' scroll spans it. */
    private static final double RAIL_SIDE = 10;
    /** The shortest round drawn while files go up, so a round just started still shows. */
    private static final double RING_MIN = 0.02;

    private final ChatList list;
    private final Consumer<String> choose;
    private final RowMenus menus;
    private final VBox networks = new VBox(6);
    private final ScrollPane scroll = new ScrollPane(networks);
    /** Kept between drawings: the rail is drawn on every change of the list, several times a second on a busy account. */
    private final Map<String, Button> places = new LinkedHashMap<>();
    private final Map<Network, Button> networkButtons = new EnumMap<>(Network.class);
    private final Button addAccount;
    private final Button settings;
    /** Over the settings gear while files go up to the cloud: how far the round got. */
    private final Arc cloudRing = new Arc();
    private final Region separator = new Region();
    private final StackPane gear;
    private final Region grow = new Region();

    /** {@code choose}: tells the core a button was chosen (the list puts the keyboard where it leads). */
    public Rail(ChatList list, Consumer<String> choose, RowMenus menus) {
        this.list = list;
        this.choose = choose;
        this.menus = menus;
        getStyleClass().add("rail");
        setAlignment(Pos.TOP_CENTER);
        setSpacing(6);
        addAccount = railButton(Icons.icon(Icons.PLUS, 20));
        addAccount.getStyleClass().add("rail-add");
        settings = railButton(Icons.icon(Icons.SETTINGS, 20));
        gear = gear();
        setVgrow(grow, Priority.ALWAYS);
        networks.setAlignment(Pos.TOP_CENTER);
        separator.getStyleClass().add("rail-separator");
        networkScroll();
        draw();
    }

    /** The cloud's round, drawn over the gear: the rail never moves. */
    private StackPane gear() {
        cloudRing.getStyleClass().add("rail-cloud-ring");
        cloudRing.setFill(null);
        cloudRing.setStartAngle(90);
        cloudRing.setType(ArcType.OPEN);
        cloudRing.setMouseTransparent(true);
        cloudRing.setManaged(false); // drawn over the gear, never part of the layout: the rail doesn't move
        cloudRing.setVisible(false);
        StackPane g = new StackPane(settings, cloudRing);
        g.setPickOnBounds(false);
        cloudRing.centerXProperty().bind(g.widthProperty().divide(2));
        cloudRing.centerYProperty().bind(g.heightProperty().divide(2));
        cloudRing.radiusXProperty().bind(settings.heightProperty().divide(2).subtract(2));
        cloudRing.radiusYProperty().bind(cloudRing.radiusXProperty());
        return g;
    }

    /**
     * The networks scroll when they don't fit (many networks, a short window, large text), so the buttons below them
     * stay in sight; a thin bar in the rail's margin says there are more. As tall as its content otherwise. Focus
     * brings a button into view. It spans the rail's padding so a button's badge isn't cut off.
     */
    private void networkScroll() {
        networks.setPadding(new Insets(2, RAIL_SIDE, 2, RAIL_SIDE));
        scroll.getStyleClass().add("rail-scroll");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.setFocusTraversable(false);
        scroll.setMinHeight(0);
        scroll.prefViewportHeightProperty().bind(networks.heightProperty());
        scroll.setMaxHeight(USE_PREF_SIZE);
        setMargin(scroll, new Insets(0, -RAIL_SIDE, 0, -RAIL_SIDE));
    }

    /** Scrolls the networks so {@code b} shows whole (keyboard focus). */
    private void reveal(Button b) {
        double content = networks.getHeight();
        double view = scroll.getViewportBounds().getHeight();
        if (content <= view) return;
        double top = b.getBoundsInParent().getMinY();
        double bottom = b.getBoundsInParent().getMaxY();
        double shown = scroll.getVvalue() * (content - view);
        if (top < shown) scroll.setVvalue(top / (content - view));
        else if (bottom > shown + view) scroll.setVvalue((bottom - view) / (content - view));
    }

    private static Button railButton(Node graphic) {
        Button b = new Button();
        b.setGraphic(graphic);
        b.getStyleClass().add("rail-button");
        b.setTooltip(new Tooltip());
        return b;
    }

    /** The rail as the core says it now. FX thread. */
    public void draw() {
        RailView v = list.rail();
        List<Node> top = new ArrayList<>();
        for (RailButton p : v.places()) top.add(show(places.computeIfAbsent(p.id(), this::place), p));
        List<Node> shown = new ArrayList<>();
        for (RailButton n : v.networks()) {
            Network network = n.network();
            if (network != null) shown.add(show(networkButtons.computeIfAbsent(network, this::network), n));
        }
        if (!networks.getChildren().equals(shown)) networks.getChildren().setAll(shown);
        show(addAccount, v.addAccount());
        show(settings, v.settings());
        double ring = v.settings().ring();
        cloudRing.setVisible(ring >= 0);
        cloudRing.setLength(ring >= 0 ? -360 * Math.max(RING_MIN, ring) : 0);
        top.addAll(List.of(separator, scroll));
        for (RailButton p : v.below()) top.add(show(places.computeIfAbsent(p.id(), this::place), p));
        top.addAll(List.of(addAccount, grow, gear));
        if (!getChildren().equals(top)) getChildren().setAll(top);
    }

    /** A place's button, its icon by what it opens. */
    private Button place(String id) {
        Button b = railButton(Icons.icon(switch (id) {
            case "view:ARCHIVED" -> Icons.ARCHIVE;
            case "view:FOLDERS" -> Icons.FOLDER;
            default -> Icons.INBOX;
        }, 20));
        // Every network's archived chats; dimmed so it doesn't compete with the networks. Search still finds them.
        if ("view:ARCHIVED".equals(id)) b.getStyleClass().add("rail-archive");
        return b;
    }

    private Button network(Network n) {
        Button b = railButton(NetworkIcons.tile(n, 26, "rail-network"));
        b.focusedProperty().addListener((o, was, is) -> { if (is) reveal(b); });
        return b;
    }

    /** {@code b} drawn as the core's {@code r}: its words, marks and badge; chosen and its menu told back by its id. */
    private Button show(Button b, RailButton r) {
        b.getTooltip().setText(r.label());
        b.setAccessibleText(r.a11y());
        b.setOnAction(e -> choose.accept(r.id()));
        b.setOnContextMenuRequested(e -> {
            ContextMenu m = menus.menu(r.id(), b::requestFocus);
            if (m == null) return;
            if (e.isKeyboardTrigger()) {
                Bounds at = b.localToScreen(b.getBoundsInLocal());
                m.show(b, at.getMaxX(), at.getMinY());
            } else {
                m.show(b, e.getScreenX(), e.getScreenY());
            }
        });
        Nodes.style(b, "active", r.active());
        Nodes.style(b, "rail-broken", r.mark() == RailButton.Mark.BROKEN);
        Nodes.style(b, "rail-recovering", r.mark() == RailButton.Mark.RECOVERING);
        setUnreadBadge(b, r.badge());
        return b;
    }

    /**
     * Shows {@code badge} ("" for none) on the button. A button lives for the whole session, so the second call must
     * reuse the wrapper the first one made (it is the button's graphic): wrapping again kept the old number inside forever.
     */
    static void setUnreadBadge(Button b, String badge) {
        Node g = b.getGraphic();
        StackPane wrap = g instanceof StackPane sp && sp.getStyleClass().contains("rail-graphic") ? sp : null;
        if (wrap == null) {
            wrap = new StackPane(g);
            wrap.getStyleClass().add("rail-graphic");
            b.setGraphic(wrap);
        }
        // One badge per button, kept: the rail is drawn on every change to the chats, and a new label repaints it.
        Label shown = (Label) wrap.getChildren().stream().filter(n -> n.getStyleClass().contains("rail-badge")).findFirst().orElse(null);
        if (shown == null && !badge.isEmpty()) shown = newBadge(wrap);
        if (shown != null) {
            if (!badge.isEmpty()) shown.setText(badge);
            shown.setVisible(!badge.isEmpty());
        }
    }

    private static Label newBadge(StackPane wrap) {
        Label badge = new Label();
        badge.getStyleClass().add("rail-badge");
        StackPane.setAlignment(badge, Pos.TOP_RIGHT);
        badge.setTranslateX(12);
        badge.setTranslateY(-10);
        wrap.getChildren().add(badge);
        return badge;
    }
}
