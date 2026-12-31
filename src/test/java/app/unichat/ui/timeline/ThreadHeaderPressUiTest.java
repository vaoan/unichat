package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.support.I18n;
import app.unichat.ui.Covers;
import app.unichat.ui.FxWait;
import app.unichat.ui.Person;
import app.unichat.ui.PersonWindow;
import app.unichat.ui.Shortcuts;
import javafx.scene.Node;
import javafx.scene.input.KeyCode;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The open chat's header, pressed as a person does: the chat's panel, favourite, archive, its menu, its server. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ThreadHeaderPressUiTest {
    private static final String CHANNEL = "!srv-general:demo";

    private @Nullable PersonWindow window;

    @AfterEach
    void close() throws Exception {
        if (window != null) window.close();
    }

    private PersonWindow open(String chatId) throws InterruptedException {
        window = PersonWindow.open(new MockChatService(), chatId);
        return window;
    }

    private Person p() {
        return Present.of(window).person;
    }

    private Chat family() {
        return Present.of(Present.of(window).svc.chat(PersonWindow.FAMILY));
    }

    private boolean infoShown() throws InterruptedException {
        return FxWait.fx(() -> {
            Node info = Present.of(window).view.lookup(".side-panel .info-pane");
            return info != null && info.getScene() != null && info.isVisible();
        });
    }

    @Test
    @Covers({"timeline/ThreadPane.java:infoButton", "timeline/ThreadTitle.java:row.titles.setOnMouseClicked", "key:INFO"})
    void theInfoButtonTheNamesAndTheKeyEachShowAndHideTheChatsPanel() throws Exception {
        PersonWindow w = open(PersonWindow.FAMILY);
        Node info = w.control(I18n.t("thread.chatInfo"));
        Person.reachable(info);
        p().press(info);
        FxWait.until("ⓘ shows the chat's panel", this::infoShown);
        p().press(info);
        FxWait.until("pressed again, it goes", () -> !infoShown());

        Node names = w.find(".thread-header .thread-title");
        p().press(names);
        FxWait.until("a click on the names shows it", this::infoShown);
        p().press(names);
        FxWait.until("and hides it", () -> !infoShown());

        p().shortcut(KeyCode.SHIFT, KeyCode.I);
        FxWait.until("⌘⇧I shows it", this::infoShown);
        p().shortcut(KeyCode.SHIFT, KeyCode.I);
        FxWait.until("and hides it", () -> !infoShown());
    }

    @Test
    @Covers("timeline/ThreadPane.java:ThreadPane.thread.favorite")
    void theStarMakesTheChatAFavourite() throws Exception {
        PersonWindow w = open(PersonWindow.FAMILY);
        boolean before = family().favorite();
        Node star = w.control(I18n.t("thread.favorite"));
        Person.reachable(star);
        p().press(star);
        FxWait.until("the chat's favourite flag turned", () -> family().favorite() != before);
    }

    @Test
    @Covers({"timeline/ThreadPane.java:ThreadPane.thread.archive", "key:ARCHIVE"})
    void theBoxAndItsKeyArchiveTheChat() throws Exception {
        PersonWindow w = open(PersonWindow.FAMILY);
        Node archive = w.control(I18n.t("thread.archive", Shortcuts.keysOf(app.unichat.api.KeyAction.ARCHIVE)));
        Person.reachable(archive);
        p().press(archive);
        FxWait.until("the chat archived", () -> family().archived());

        FxWait.onFx(() -> family().setArchived(false));
        FxWait.settled();
        FxWait.onFx(() -> w.view.openChatId(PersonWindow.FAMILY));
        FxWait.settled();
        p().press(ComposerHands.box(w)); // the keyboard in the window, on the open chat
        p().shortcut(KeyCode.E);
        FxWait.until("⌘E archives it too", () -> family().archived());
    }

    @Test
    @Covers("timeline/ThreadPane.java:headerButtons.thread.moreOptions")
    void theChatsMenuStaysWhileThePointerGoesToItAndEscClosesIt() throws Exception {
        PersonWindow w = open(PersonWindow.FAMILY);
        Node more = w.control(I18n.t("thread.moreOptions"));
        Person.reachable(more);
        Person.Opened menu = p().opens(more).staysWhilePointerLeaves();
        assertFalse(FxWait.fx(menu::texts).isEmpty(), "the chat's menu, as the core offers it");
        menu.dismiss();
    }

    @Test
    @Covers("timeline/ThreadTitle.java:serverLink")
    void theServersNameOpensItsChannelsInTheList() throws Exception {
        PersonWindow w = open(CHANNEL);
        Node server = w.find(".thread-header .thread-server");
        Person.reachable(server);
        p().press(server);
        FxWait.until("the server's channels in the list", () -> {
            Node space = w.view.lookup(".space-view");
            return space != null && space.isVisible() && space.getScene() != null;
        });
        assertFalse(infoShown(), "its own click: the names' (the chat's panel) isn't run too");
    }
}
