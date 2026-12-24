package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.service.ChatChanges;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.input.ContextMenuEvent;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Java window draws the menus the core offers (the open chat's "⋯", a server's header, a favorite folder) and tells it the choice. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class CoreMenusUiTest {
    private static final String FAMILIA = "!family:demo";
    private static final String SERVER = "!server:demo";

    @SuppressWarnings("NullAway.Init") // set by openWindow before every test
    private MockChatService svc;
    @SuppressWarnings("NullAway.Init") // set by openWindow before every test
    private Scene scene;
    @SuppressWarnings("NullAway.Init") // set by openWindow before every test
    private ChatListPane pane;

    @BeforeAll
    static void toolkit() throws Exception {
        System.setProperty("java.awt.headless", "true");
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false); // each test closes its window: the toolkit must outlive it
    }

    @BeforeEach
    void openWindow() throws Exception {
        svc = new MockChatService();
        scene = FxWait.fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            MainView view = new MainView(svc, stage, () -> { }, url -> { });
            Scene sc = new Scene(view, 1000, 760);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            return sc;
        });
        FxWait.until("the chat list shows", () -> !scene.getRoot().lookupAll(".chat-list .list-cell").isEmpty());
        FxWait.settled();
        pane = FxWait.fx(() -> (ChatListPane) scene.getRoot().lookupAll("*").stream()
                .filter(ChatListPane.class::isInstance).findFirst().orElseThrow());
    }

    @AfterEach
    void closeWindow() throws Exception {
        svc.stop();
        FxWait.onFx(() -> {
            ((Stage) scene.getWindow()).close();
        });
    }

    /** The menu showing whose owner is {@code owner}, if any. */
    private static @Nullable ContextMenu menuOf(Node owner) {
        return Window.getWindows().stream().filter(w -> w instanceof ContextMenu m && m.isShowing() && m.getOwnerNode() == owner)
                .map(ContextMenu.class::cast).findFirst().orElse(null);
    }

    private static List<String> texts(ContextMenu m) {
        return m.getItems().stream().filter(i -> !(i instanceof SeparatorMenuItem)).map(MenuItem::getText).toList();
    }

    private static MenuItem item(ContextMenu m, String id) {
        return m.getItems().stream().filter(i -> id.equals(i.getId())).findFirst().orElseThrow(() -> new AssertionError("no " + id));
    }

    private Button button(String accessible) {
        return scene.getRoot().lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> accessible.equals(b.getAccessibleText()) && b.isVisible()).findFirst()
                .orElseThrow(() -> new AssertionError("no button " + accessible));
    }

    private void openChat(String id) throws InterruptedException {
        FxWait.onFx(() -> pane.openChatRow(id));
        FxWait.until("the chat open", () -> {
            Node title = scene.getRoot().lookup(".thread-title");
            return title instanceof Label l && l.getText().equals(Present.of(svc.chat(id)).title());
        });
        FxWait.settled();
    }

    @Test
    void theOpenChatsMoreButtonIsTheChatsMenuFromTheCore() throws Exception {
        openChat(FAMILIA);
        Button more = FxWait.fx(() -> button(I18n.t("thread.moreOptions")));
        FxWait.onFx(more::fire);
        ContextMenu m = Present.of(FxWait.fx(() -> menuOf(more)));
        List<String> shown = FxWait.fx(() -> texts(m));
        assertTrue(shown.contains(I18n.t("chatMenu.favorite")), shown.toString());
        assertTrue(shown.contains(I18n.t("chatMenu.leaveGroup")) || shown.contains(I18n.t("chatMenu.deleteChat")), shown.toString());
        assertTrue(FxWait.fx(() -> item(m, "leave").getStyleClass().contains("danger")));
        FxWait.onFx(() -> {
            item(m, "favorite").fire();
            m.hide();
        });
        FxWait.until("the core favorited it", () -> Present.of(svc.chat(FAMILIA)).favorite());
    }

    @Test
    void aChoiceTheCoreRefusesIsSaid() throws Exception {
        ContextMenu m = Present.of(FxWait.fx(() -> pane.menuFor(FAMILIA)));
        ChatChanges.change(svc, FAMILIA, c -> c.setFavorite(true)); // favorited elsewhere, after the menu was drawn
        FxWait.onFx(() -> item(m, "favorite").fire());
        FxWait.until("the window says why", () -> scene.getRoot().lookupAll(".toast").stream()
                .anyMatch(n -> n instanceof Label l && l.isVisible() && I18n.t("menu.gone").equals(l.getText())));
        assertTrue(Present.of(svc.chat(FAMILIA)).favorite(), "nothing toggled back");
    }

    @Test
    void aServersHeaderReadsItsChannelsAsTheCoreOffers() throws Exception {
        for (String ch : List.of("!srv-general:demo", "!srv-memes:demo")) ChatChanges.change(svc, ch, c -> c.setUnreadCount(2));
        FxWait.onFx(() -> pane.showSpace(SERVER));
        FxWait.until("its channels show", () -> scene.getRoot().lookup(".space-view") != null && scene.getRoot().lookup(".space-view").isVisible());
        FxWait.settled();
        Button mark = FxWait.fx(() -> button(I18n.t("spaceChannels.markAllRead")));
        assertFalse(FxWait.fx(mark::isDisabled), "offered while a channel is unread");
        FxWait.onFx(mark::fire);
        FxWait.until("every channel read", () -> !Present.of(svc.chat("!srv-general:demo")).isUnread()
                && !Present.of(svc.chat("!srv-memes:demo")).isUnread());
        FxWait.until("nothing left to read", mark::isDisabled);
    }

    @Test
    void aFavoriteFolderTileHasItsMenu() throws Exception {
        String work = svc.createFolder("Trabajo");
        svc.setFolderFavorite(work, true);
        FxWait.until("its tile shows", () -> scene.getRoot().lookup(".favorite-folder") != null);
        FxWait.settled();
        Node tile = FxWait.fx(() -> scene.getRoot().lookup(".favorite-folder"));
        FxWait.onFx(() -> Event.fireEvent(tile, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 0, 0, 0, 0, true, null)));
        ContextMenu m = Present.of(FxWait.fx(() -> Window.getWindows().stream()
                .filter(w -> w instanceof ContextMenu c && c.isShowing() && c.getOwnerWindow() == scene.getWindow())
                .map(ContextMenu.class::cast).findFirst().orElse(null)));
        assertEquals(List.of(I18n.t("folders.rename"), I18n.t("folders.unfavorite"), I18n.t("folders.delete")), FxWait.fx(() -> texts(m)));
        FxWait.onFx(() -> {
            item(m, "rename").fire();
            m.hide();
        });
        FxWait.until("its question", () -> scene.getRoot().lookup(".ask-sheet") != null);
        Button cancel = FxWait.fx(() -> scene.getRoot().lookup(".ask-sheet").lookupAll(".button").stream().map(Button.class::cast)
                .filter(b -> I18n.t("folders.dialog.cancel").equals(b.getText())).findFirst().orElseThrow());
        FxWait.onFx(cancel::fire);
        FxWait.until("the keyboard is back on the tile", () -> scene.getFocusOwner() == tile);
    }

    @Test
    void aSnapshotsQuestionTheCoreDoesntOfferHereSaysSo() throws Exception {
        MainView view = FxWait.fx(() -> (MainView) scene.getRoot());
        // The inbox, no chat open: no new folder offered.
        assertThrows(IllegalStateException.class, () -> FxWait.onFx(() -> view.showFolderDialog(false)));
    }
}
