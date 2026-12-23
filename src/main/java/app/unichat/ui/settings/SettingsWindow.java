package app.unichat.ui.settings;

import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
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

import java.util.Set;
import java.util.function.Consumer;

/**
 * The settings window (⌘, / Ctrl+,): the core's pages ({@link SettingsPages}) listed on the left, the one the core says
 * this window shows on the right, drawn by {@link PageView}. Every change goes to the core at once, and the window draws
 * again whenever the core says the page changed.
 */
public final class SettingsWindow {
    /**
     * Pages this window still draws itself, until each moves to the core: the accounts' list until the vault's sign-ins
     * join it, the sign-in ("addAccount") until it is the core's, and the cloud.
     */
    private static final Set<String> OWN = Set.of("accounts", "addAccount", "cloud");

    private static @Nullable Stage open;
    private static @Nullable SettingsPages pages;
    private static @Nullable AccountsPane accounts;
    private static @Nullable Drawn drawnNow;

    private SettingsWindow() {}

    /** The open settings window, if any (used by the snapshot diagnostics). */
    public static @Nullable Stage current() { return open; }

    /** The accounts page while it is showing, else null. */
    public static @Nullable AccountsPane accountsPage() { return accounts; }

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
        if (roles.place().place().sheet().kind() != app.unichat.api.WindowState.Sheet.Kind.SETTINGS) settings.show("accounts");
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
                String asked = legacy.roles().place().place().sheet().page(); // a page the core has none of yet ("addAccount")
                String id = OWN.contains(asked) ? asked : settings.page().id();
                PageView v = view;
                if (id.equals(page)) { // the same page: its values again; one this window still builds keeps itself
                    if (v != null) v.refresh();
                    return;
                }
                page = id;
                view = null;
                if (OWN.contains(id)) {
                    content.setCenter(legacy.page(id));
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
        Node page(String id) {
            dispose();
            if ("cloud".equals(id)) return scrolled(CloudPage.build(toast));
            AccountsPane pane = new AccountsPane(svc, toast, chat -> {
                stage.close();
                openChatId.accept(chat);
            });
            accounts = pane;
            pane.getStyleClass().add("settings-page");
            if ("addAccount".equals(id)) { // the sign-in, for the network the core was asked for, or the picker
                app.unichat.model.Network n = roles.place().place().sheet().network();
                if (n != null) pane.startLogin(n);
                else pane.showPicker();
            }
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
