package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.SettingsPages;
import app.unichat.model.Member;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import app.unichat.Present;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The profile's actions, the core's ({@link ChatList#info}): drawn as it words and ticks them, each told back as the
 * chat's menu's, the chat's options among them; leaving isn't one a stray click reaches. Its subtitle and members are the
 * core's words too.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class InfoActionsUiTest {
    private static final String WINDOW = "profile";

    private static InfoPane shown(MockChatService svc, String id) throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        WindowViews.ofItsOwn(svc).place(WINDOW).open(id); // the panel is the open chat's
        InfoPane pane = FxWait.fx(() -> {
            InfoPane p = InfoPanes.of(svc, WINDOW, t -> { });
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(p, 360, 900));
            stage.show();
            p.show(Present.of(svc.chat(id)));
            return p;
        });
        FxWait.until("the actions show", () -> !pane.lookupAll(".info-action").isEmpty());
        return pane;
    }

    private static List<Button> actions(InfoPane pane) throws InterruptedException {
        return FxWait.fx(() -> pane.lookupAll(".info-action").stream().map(n -> (Button) n).toList());
    }

    @Test
    void theCoresActionsAreDrawnAndEachIsToldBack() throws Exception {
        MockChatService svc = new MockChatService();
        String id = "!family:demo";
        svc.setLowPriority(id, false).get(); // the test data folder is the whole run's
        svc.setMuted(id, false).get();
        InfoPane pane = shown(svc, id);
        ChatList list = WindowViews.ofItsOwn(svc).list(WINDOW);
        List<Button> actions = actions(pane);
        List<String> names = FxWait.fx(() -> actions.stream().map(Button::getAccessibleText).toList());
        assertEquals(list.info(id).actions().stream().map(a -> a.item().label()).toList(), names, "the core's words, in its order");
        assertEquals(6, actions.size());
        Button low = actions.get(names.indexOf(I18n.t("info.toLowPriority")));
        FxWait.onFx(low::fire);
        FxWait.until("told to the core", () -> Present.of(svc.chat(id)).lowPriority());
        svc.setLowPriority(id, false).get();
        Button mute = actions.get(names.indexOf(I18n.t("info.mute")));
        FxWait.onFx(mute::fire);
        FxWait.until("muted", () -> Present.of(svc.chat(id)).muted());
        FxWait.onFx(pane::refresh);
        Button muted = FxWait.fx(() -> actions(pane).getFirst());
        assertEquals(I18n.t("info.activated", I18n.t("info.unmute")), FxWait.fx(muted::getAccessibleText), "the core says it's on");
        assertTrue(FxWait.fx(() -> muted.getStyleClass().contains("active")), "and ticks it");
        svc.setMuted(id, false).get();
        Button options = FxWait.fx(() -> actions(pane).getLast());
        assertEquals(I18n.t("thread.chatOptions"), FxWait.fx(options::getAccessibleText));
        FxWait.onFx(options::fire);
        FxWait.until("the core puts the chat's options over the window", () -> {
            var sheet = WindowViews.ofItsOwn(svc).place(WINDOW).place().sheet();
            return SettingsPages.CHAT.equals(sheet.page());
        });
        assertEquals(id, WindowViews.ofItsOwn(svc).place(WINDOW).place().chatId(), "for this chat");
        assertTrue(FxWait.fx(() -> pane.lookupAll(".danger-button").isEmpty()), "leaving is in the options now, not here");
        WindowViews.ofItsOwn(svc).place(WINDOW).closeSheet();
        FxWait.onFx(() -> pane.getScene().getWindow().hide());
        svc.stop();
    }

    @Test
    void theSubtitleAndTheMembersAreTheCoresWordsOneselfSaidAsSuch() throws Exception {
        MockChatService svc = new MockChatService();
        String id = "!family:demo";
        Present.of(svc.chat(id)).setMembers(List.of(new Member(svc.myUserId(), "Yo", null), new Member("@ana:x", "Ana", null)));
        InfoPane pane = shown(svc, id);
        ChatList.Info info = WindowViews.ofItsOwn(svc).list(WINDOW).info(id);
        List<String> texts = FxWait.fx(() -> pane.lookupAll(".label").stream().map(n -> ((Label) n).getText()).toList());
        assertTrue(texts.contains(info.subtitle()), texts.toString());
        assertTrue(texts.contains(info.membersTitle()), texts.toString());
        assertTrue(texts.contains(I18n.t("info.you", "Yo")), "the core says which one is me: " + texts);
        FxWait.onFx(() -> pane.getScene().getWindow().hide());
        svc.stop();
    }
}
