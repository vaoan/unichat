package app.unichat.ui.settings;

import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.ChatService;
import app.unichat.ui.Showing;
import app.unichat.ui.Theme;
import app.unichat.ui.login.AccountsPane;
import app.unichat.support.I18n;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * The settings window (⌘, / Ctrl+,): the core's pages ({@link SettingsPages}) listed on the left, the one the core says
 * this window shows on the right, drawn by {@link PageView}. Every change goes to the core at once, and the window draws
 * again whenever the core says the page changed.
 */
public final class SettingsWindow {
    /** The page this window still draws itself until the sign-in is the core's: adding an account ("addAccount"). */
    static final String OWN = app.unichat.api.SignIns.PAGE;

    private static @Nullable Stage open;
    private static @Nullable SettingsPages pages;
    private static @Nullable AccountsPane accounts;
    private static @Nullable Drawn drawnNow;

    private SettingsWindow() {}

    /** The open settings window, if any (used by the snapshot diagnostics). */
    public static @Nullable Stage current() { return open; }

    /** The sign-in while it is showing, else null. */
    public static @Nullable AccountsPane accountsPage() { return accounts; }

    /** Shows adding an account, on {@code network}'s sign-in or the networks to pick from (null), in the open window. */
    public static void signIn(WindowRoles roles, @Nullable Network network) {
        roles.settings().show(OWN);
        roles.place().showSheet(new Sheet(Sheet.Kind.SETTINGS, network, OWN)); // the network asked, or none
        Drawn d = drawnNow;
        if (d != null) d.redraw();
    }

    /** The id of the page showing ("appearance"), or null when the window is closed. */
    public static @Nullable String currentPage() {
        SettingsPages p = pages;
        return open == null || p == null ? null : p.page().id();
    }

    /** Shows the page named {@code page}: its id ("accessibility") or the start of its shown title. */
    public static void select(String page) {
        SettingsPages p = pages;
        if (open == null || p == null) return;
        String id = p.nav().stream().filter(n -> n.id().equals(page) || n.title().startsWith(page))
                .map(SettingsPages.Nav::id).findFirst().orElse(page); // else one reached from another: the core says whether it is
        p.show(id);
        Drawn d = drawnNow;
        if (d != null) d.redraw();
    }

    /** Opens the window (or brings it forward) on this window's settings, {@code roles}'. */
    public static void show(Window owner, ChatService given, WindowRoles roles, Consumer<String> openChatId,
                            Consumer<String> toast) {
        Stage shown = open;
        if (shown != null) {
            shown.toFront();
            return;
        }
        ChatService svc = app.unichat.service.WindowSide.of(given); // the core, as this window speaks to it
        SettingsPages settings = roles.settings();
        if (roles.place().place().sheet().kind() != Sheet.Kind.SETTINGS) settings.show("accounts");
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle(I18n.t("settings.title"));
        BorderPane content = new BorderPane();
        content.getStyleClass().add("settings-content");
        ListView<SettingsPages.Nav> nav = new ListView<>();
        nav.getStyleClass().add("settings-nav");
        nav.setCellFactory(l -> new ListCell<>() {
            @Override protected void updateItem(SettingsPages.@Nullable Nav item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.title());
            }
        });
        Legacy legacy = new Legacy(svc, stage, roles, openChatId, toast);
        Drawn drawn = new Drawn(settings, content, nav, legacy);
        nav.getSelectionModel().selectedItemProperty().addListener((o, a, chosen) -> {
            if (chosen != null && !drawn.drawing && !chosen.id().equals(settings.page().id())) {
                settings.show(chosen.id());
                drawn.redraw();
            }
        });
        BorderPane root = new BorderPane(content);
        root.setLeft(nav);
        root.getStyleClass().add("settings-root");
        Scene scene = new Scene(root, 820, 580);
        Theme.register(scene);
        stage.setScene(scene);
        var _ = Showing.whileShowing(root, () -> {
            settings.onChanged(() -> Platform.runLater(drawn::redraw));
            drawn.redraw();
        }, () -> settings.onChanged(null));
        stage.setOnHidden(e -> {
            settings.onChanged(null);
            legacy.dispose();
            accounts = null;
            open = null;
            pages = null;
            drawnNow = null;
            roles.place().closeSheet();
            scene.setRoot(new javafx.scene.layout.Pane()); // a closed stage keeps its scene: the page leaves it (a code copied goes off the clipboard)
        });
        open = stage;
        pages = settings;
        drawnNow = drawn;
        drawn.redraw();
        stage.show();
    }

    /** What the window shows now, drawn again as the core says. */
    private static final class Drawn {
        private final SettingsPages settings;
        private final BorderPane content;
        private final ListView<SettingsPages.Nav> nav;
        private final Legacy legacy;
        private @Nullable String page;
        private @Nullable PageView view;
        boolean drawing;

        Drawn(SettingsPages settings, BorderPane content, ListView<SettingsPages.Nav> nav, Legacy legacy) {
            this.settings = settings;
            this.content = content;
            this.nav = nav;
            this.legacy = legacy;
        }

        void redraw() {
            drawing = true;
            try {
                var list = settings.nav();
                if (!list.equals(nav.getItems())) nav.getItems().setAll(list);
                list.stream().filter(SettingsPages.Nav::current).findFirst().ifPresent(n -> nav.getSelectionModel().select(n));
                Sheet asked = legacy.roles().place().place().sheet(); // a page the core has none of yet ("addAccount")
                boolean own = OWN.equals(asked.page());
                Network on = asked.network();
                String id = own ? OWN + "/" + (on == null ? "" : on.name()) : settings.page().id(); // another network: built again
                PageView v = view;
                if (id.equals(page)) { // the same page: its values again; one this window still builds keeps itself
                    if (v != null) v.refresh();
                    return;
                }
                page = id;
                view = null;
                if (own) {
                    content.setCenter(legacy.page(on));
                    return;
                }
                legacy.dispose();
                PageView fresh = new PageView(settings, this::redraw);
                view = fresh;
                content.setCenter(scrolled(fresh));
            } finally {
                drawing = false;
            }
        }
    }

    static Node scrolled(Node page) {
        ScrollPane sp = new ScrollPane(page);
        sp.setFitToWidth(true);
        sp.getStyleClass().add("settings-scroll");
        return sp;
    }

    /** The pages this window still draws itself, as it did before they move to the core. */
    private record Legacy(ChatService svc, Stage stage, WindowRoles roles, Consumer<String> openChatId, Consumer<String> toast) {
        /** The sign-in, for {@code network} or the networks to pick from; done or left, the core's accounts page. */
        Node page(@Nullable Network network) {
            dispose();
            AccountsPane pane = new AccountsPane(svc, toast, chat -> {
                stage.close();
                openChatId.accept(chat);
            }, () -> select("accounts"));
            accounts = pane;
            pane.getStyleClass().add("settings-page");
            if (network != null) pane.startLogin(network);
            return pane;
        }

        void dispose() {
            AccountsPane old = accounts;
            if (old != null) old.dispose();
            accounts = null;
        }
    }

    /** The window closes, if open (the session signed out: the window shows its sign-in). */
    public static void close() {
        Stage shown = open;
        if (shown != null) shown.close();
    }
}
