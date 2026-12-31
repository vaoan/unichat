package app.unichat.ui.settings;

import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.ui.Showing;
import app.unichat.ui.LetGo;
import app.unichat.ui.Theme;
import app.unichat.ui.login.SignInEmbeds;
import app.unichat.ui.login.SignInPane;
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
    /** The page drawn from the core's sign-in ({@link app.unichat.api.SignIns}), not its settings: adding an account. */
    static final String OWN = app.unichat.api.SignIns.PAGE;

    private static @Nullable Stage open;
    private static @Nullable SettingsPages pages;
    private static @Nullable SignInPane signingIn;
    private static @Nullable Drawn drawnNow;

    private SettingsWindow() {}

    /** The open settings window, if any (used by the snapshot diagnostics). */
    public static @Nullable Stage current() { return open; }

    /** The sign-in while it is showing, else null. */
    public static @Nullable SignInPane signInPage() { return signingIn; }

    /** Shows adding an account, on {@code network}'s sign-in or the networks to pick from (null), in the open window. */
    public static void signIn(WindowRoles roles, @Nullable Network network) {
        roles.signIns().start(network); // the core moves the window's sheet to it
        Drawn d = drawnNow;
        if (d != null) d.redraw();
    }

    /** The id of the page showing ("appearance"), or null when the window is closed. */
    public static @Nullable String currentPage() {
        SettingsPages p = pages;
        return open == null || p == null ? null : p.page().id();
    }

    /** Shows the page {@code id} ("accessibility"); the core says whether it is one. */
    public static void select(String id) {
        SettingsPages p = pages;
        if (open == null || p == null) return;
        p.show(id);
        Drawn d = drawnNow;
        if (d != null) d.redraw();
    }

    /** Opens the window (or brings it forward) on this window's settings, {@code roles}'. */
    public static void show(Window owner, WindowRoles roles, Consumer<String> openChatId) {
        Stage shown = open;
        if (shown != null) {
            shown.toFront();
            return;
        }
        SettingsPages settings = roles.settings();
        if (!draws(roles.place().place().sheet())) settings.show(""); // the core's first page
        Stage stage = new Stage();
        stage.initOwner(owner);
        stage.setTitle(I18n.t("settings.title"));
        BorderPane content = new BorderPane();
        content.getStyleClass().add("settings-content");
        ListView<SettingsPages.Nav> nav = new ListView<>();
        nav.getStyleClass().add("settings-nav");
        nav.setAccessibleText(I18n.t("settings.navList")); // a screen reader said nothing for the list of pages
        nav.setCellFactory(l -> new ListCell<>() {
            @Override protected void updateItem(SettingsPages.@Nullable Nav item, boolean empty) {
                super.updateItem(item, empty);
                app.unichat.support.Drawing.run(() -> setText(empty || item == null ? null : item.title()));
            }
        });
        SignInPage signIn = new SignInPage(stage, roles, openChatId);
        Drawn drawn = new Drawn(settings, content, nav, signIn);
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
        }, () -> LetGo.quietly("The settings", () -> settings.onChanged(null)));
        stage.setOnHidden(e -> {
            // The window's own first: a core already gone (its link closed) leaves no window open for the next one.
            signingIn = null;
            open = null;
            pages = null;
            drawnNow = null;
            scene.setRoot(new javafx.scene.layout.Pane()); // a closed stage keeps its scene: the page leaves it (a code copied goes off the clipboard)
            LetGo.quietly("The settings", () -> settings.onChanged(null));
            LetGo.quietly("The settings sheet", () -> {
                if (draws(roles.place().place().sheet())) roles.place().closeSheet(); // a sheet put since is another's
            });
        });
        open = stage;
        pages = settings;
        drawnNow = drawn;
        drawn.redraw();
        stage.show();
    }

    /** Whether this window draws sheet {@code s}: a settings page, but a chat's options (drawn over the chat). */
    public static boolean draws(Sheet s) {
        return s.kind() == Sheet.Kind.SETTINGS && !SettingsPages.CHAT.equals(s.page());
    }

    /** What the window shows now, drawn again as the core says. */
    private static final class Drawn {
        private final SettingsPages settings;
        private final BorderPane content;
        private final ListView<SettingsPages.Nav> nav;
        private final SignInPage signIn;
        private @Nullable String page;
        private @Nullable PageView view;
        boolean drawing;

        Drawn(SettingsPages settings, BorderPane content, ListView<SettingsPages.Nav> nav, SignInPage signIn) {
            this.settings = settings;
            this.content = content;
            this.nav = nav;
            this.signIn = signIn;
        }

        void redraw() {
            drawing = true;
            try {
                var list = settings.nav();
                if (!list.equals(nav.getItems())) nav.getItems().setAll(list);
                list.stream().filter(SettingsPages.Nav::current).findFirst().ifPresent(n -> nav.getSelectionModel().select(n));
                // The core's sign-in for this window, while it has one: not a settings page.
                boolean own = signIn.roles().signIns().view().screen() != app.unichat.api.SignIns.Screen.NONE;
                String id = own ? OWN : settings.page().id();
                PageView v = view;
                if (id.equals(page)) { // the same page: its values again; the sign-in draws itself as the core says
                    if (v != null) v.refresh();
                    return;
                }
                page = id;
                view = null;
                signingIn = null;
                if (own) {
                    content.setCenter(signIn.pane(this::redraw));
                    return;
                }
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

    /**
     * Adding an account, drawn from the core's sign-in: a chat it goes on in closes this window and opens there, and a
     * site to sign in to opens over it.
     */
    private record SignInPage(Stage stage, WindowRoles roles, Consumer<String> openChatId) {
        /** The sign-in; {@code ended} draws what the window shows once it is over. */
        Node pane(Runnable ended) {
            app.unichat.api.SignIns signIns = roles.signIns();
            SignInPane pane = new SignInPane(signIns, chat -> {
                stage.close();
                openChatId.accept(chat);
            }, embed -> SignInEmbeds.open(stage, embed, signIns::seen), ended);
            signingIn = pane;
            pane.getStyleClass().add("settings-page");
            return pane;
        }
    }

    /** The window closes, if open (the session signed out: the window shows its sign-in). */
    public static void close() {
        Stage shown = open;
        if (shown != null) shown.close();
    }
}
