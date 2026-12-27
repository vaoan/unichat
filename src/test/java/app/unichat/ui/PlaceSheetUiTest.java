package app.unichat.ui;

import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.Network;
import app.unichat.service.DemoOlderChats;
import app.unichat.service.WindowSide;
import app.unichat.ui.settings.SettingsWindow;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The Java window draws the sheet the core puts in its place, and tells the core when the person closes it. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class PlaceSheetUiTest {
    private static final Sheet NEW_CHAT = new Sheet(Sheet.Kind.NEW_CHAT, Network.WHATSAPP, "");

    private final DemoOlderChats svc = new DemoOlderChats(); // the demo with older chats to load, for their sheet
    private final WindowRoles roles = WindowSide.roles(svc, "test-" + UUID.randomUUID());
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private MainView view;

    @BeforeEach
    void open() throws Exception {
        TimelineWindow.toolkit();
        FxWait.onFx(() -> {
            stage = new Stage();
            stage.setOpacity(0);
            view = new MainView(svc, stage, roles, () -> { }, url -> { });
            stage.setScene(new Scene(view, 1000, TimelineWindow.HEIGHT));
            stage.show();
        });
        FxWait.settled();
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            Stage settings = SettingsWindow.current();
            if (settings != null) settings.close();
            view.dispose();
            stage.close();
            stage.getScene().setRoot(new javafx.scene.layout.Pane());
        });
        svc.stop();
    }

    private @Nullable Node newChat() {
        Node n = stage.getScene().getRoot().lookup(".new-chat-pane");
        return n != null && n.isVisible() && n.getScene() != null ? n : null;
    }

    private static boolean settingsShowing() {
        Stage s = SettingsWindow.current();
        return s != null && s.isShowing();
    }

    @Test
    void aNewChatSheetTheCoreSaysOpensAndClosingItTellsTheCore() throws Exception {
        roles.place().showSheet(NEW_CHAT);
        FxWait.until("the new chat sheet", () -> newChat() != null);
        FxWait.onFx(view::hideOverlay);
        FxWait.settled();
        assertEquals(Sheet.NONE, roles.place().place().sheet(), "closed by the person: the core hears it");
    }

    @Test
    void theCoreClosingTheSheetClosesIt() throws Exception {
        roles.place().showSheet(NEW_CHAT);
        FxWait.until("the new chat sheet", () -> newChat() != null);
        roles.place().closeSheet();
        FxWait.until("the sheet gone", () -> newChat() == null);
    }

    @Test
    void anotherSheetTheCoreSaysReplacesTheOverlayWithoutClosingItself() throws Exception {
        roles.place().showSheet(NEW_CHAT);
        FxWait.until("the new chat sheet", () -> newChat() != null);
        Sheet older = new Sheet(Sheet.Kind.OLDER_CHATS, Network.WHATSAPP, "");
        roles.place().showSheet(older);
        FxWait.until("the new chat sheet gone", () -> newChat() == null);
        FxWait.settled();
        assertEquals(older, roles.place().place().sheet(), "the overlay the core replaced isn't told as the person's closing");
    }

    private @Nullable Node olderChats() {
        return stage.getScene().getRoot().lookup(".older-chats-sheet");
    }

    @Test
    void aCardOverTheOlderChatsSheetClosesItInTheCore() throws Exception {
        roles.place().showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, null, ""));
        FxWait.until("the older chats sheet", () -> olderChats() != null);
        FxWait.onFx(view::showCommandBar);
        FxWait.settled();
        assertEquals(Sheet.NONE, roles.place().place().sheet(), "the command bar took its place: else the core keeps a sheet not shown");
    }

    @Test
    void anOlderChatsSheetWithNothingToAskClosesInTheCore() throws Exception {
        roles.place().showSheet(new Sheet(Sheet.Kind.OLDER_CHATS, Network.SIGNAL, "")); // the demo's Signal has no step
        FxWait.until("the core hears it closed", () -> Sheet.NONE.equals(roles.place().place().sheet()));
        assertNull(olderChats(), "nothing drawn");
    }

    @Test
    void shortcutNAsksTheCoreForTheNewChatSheet() throws Exception {
        FxWait.onFx(() -> view.command(app.unichat.api.KeyAction.NEW_CHAT));
        FxWait.settled();
        assertEquals(new Sheet(Sheet.Kind.NEW_CHAT, null, ""), roles.place().place().sheet());
        FxWait.until("the new chat sheet", () -> newChat() != null);
    }

    @Test
    void anAlertsFixOpensTheAccountsSignInAndClosingTheSettingsTellsTheCore() throws Exception {
        roles.bars().fixAlert(Network.TELEGRAM);
        FxWait.until("the settings on the accounts", PlaceSheetUiTest::settingsShowing);
        assertEquals(new Sheet(Sheet.Kind.SETTINGS, Network.TELEGRAM, "addAccount"), roles.place().place().sheet());
        FxWait.onFx(() -> java.util.Objects.requireNonNull(SettingsWindow.current(), "shown just now").close());
        FxWait.settled();
        assertEquals(Sheet.NONE, roles.place().place().sheet(), "the settings closed: the sheet goes");
    }
}
