package app.unichat.ui.chats;

import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import javafx.scene.Node;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The favorites' tiles over the list, pressed as a person does: a tile opens its chat, its menu stays, "+N" shows them all. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class FavoritesPressUiTest {
    private static final String ANDRES = "!andres:demo";

    private @Nullable PersonWindow w;

    @AfterEach
    void close() throws Exception {
        if (w != null) w.close();
    }

    private PersonWindow open(MockChatService svc) throws InterruptedException {
        w = PersonWindow.open(svc, PersonWindow.FAMILY);
        return w;
    }

    /** The tile of row {@code rowId}, waited for. */
    private static Node tile(PersonWindow pw, String rowId) throws InterruptedException {
        return pw.find("the favorite tile of " + rowId, n -> n.getStyleClass().contains("favorite-tile") && rowId.equals(n.getUserData()));
    }

    @Test
    @Covers("chats/FavoriteTiles.java:tile.tile.setOnMouseClicked")
    void aTilePressedOpensItsChat() throws Exception {
        MockChatService svc = new MockChatService();
        svc.setFavorite(ANDRES, true).get();
        PersonWindow pw = open(svc);
        Node tile = tile(pw, ANDRES);
        Person.reachable(tile);
        pw.person.press(tile);
        FxWait.until("Andrés's chat opens", () -> ANDRES.equals(pw.view.currentChatId()));
    }

    @Test
    @Covers("chats/FavoriteTiles.java:tile.tile.setOnContextMenuRequested")
    void aTilesMenuStaysWhileThePointerGoesToItAndDoesWhatItSays() throws Exception {
        MockChatService svc = new MockChatService();
        svc.setFavorite(ANDRES, true).get();
        PersonWindow pw = open(svc);
        pw.person.opensByRightPress(tile(pw, ANDRES)).staysWhilePointerLeaves().dismiss();
        Person.Opened menu = pw.person.opensByRightPress(tile(pw, ANDRES)).staysWhilePointerLeaves();
        menu.choose(I18n.t("chatMenu.unfavorite"));
        menu.closed();
        FxWait.until("no longer a favorite", () -> !Present.of(svc.chat(ANDRES)).favorite());
    }

    /** More favorites than the row holds: its last tile, "+N", shows the favorites' list. */
    @Test
    @Covers("chats/FavoritesRow.java:FavoritesRow.more.setOnMouseClicked")
    void plusNShowsEveryFavorite() throws Exception {
        MockChatService svc = new MockChatService();
        for (Chat c : svc.chats()) if (!c.personalSpace() && !c.bridgeBot()) svc.setFavorite(c.id(), true).get();
        PersonWindow pw = open(svc);
        Node more = pw.find("+N", n -> n.getStyleClass().contains("favorite-more"));
        Person.reachable(more);
        pw.person.press(more);
        FxWait.until("the favorites' list", () -> ChatsPress.place(pw).view() == WindowState.View.FAVORITES);
        assertTrue(ChatsPress.place(pw).search().isEmpty());
    }
}
