package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.SettingsPages;
import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState.Sheet;
import app.unichat.model.SaveKind;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowViews;
import app.unichat.support.I18n;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chat's options as the window draws them: the core's page ({@link SettingsPages#CHAT}), its switches, tabs, note and
 * second "yes" drawn as it says, each change told to it at once; the core closes it once the chat is left.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ChatOptionsUiTest {
    private static final AtomicInteger WINDOWS = new AtomicInteger();
    private static final String ID = "!family:demo";

    /** The sheet in a window of its own, and the roles it draws. */
    private record Open(StackPane overlay, WindowRoles roles) {}

    /** The chat's options, put over a window by its gear as the core does; saving starts off, what's sent and what I send. */
    private static Open open(MockChatService svc) throws InterruptedException, ExecutionException {
        return open(svc, s -> s);
    }

    /** The same, the sheet drawing what {@code drawn} makes of the core's settings. */
    private static Open open(MockChatService svc, java.util.function.UnaryOperator<SettingsPages> drawn)
            throws InterruptedException, ExecutionException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
        // The test data folder is the whole run's: start from a known state, and leave it so.
        svc.setMediaHidden(ID, false).get();
        svc.setAutoSave(ID, false, Set.of()).get();
        svc.setAutoSave(ID, true, Set.of()).get();
        WindowRoles roles = WindowViews.ofItsOwn(svc).roles("options-" + WINDOWS.incrementAndGet());
        roles.place().open(ID); // the gear is the open chat's
        roles.list().act(ID, ChatList.OPTIONS, "").get();
        StackPane overlay = FxWait.fx(() -> {
            StackPane o = new StackPane();
            Stage stage = new Stage();
            stage.setOpacity(0);
            stage.setScene(new Scene(o, 600, 900));
            stage.show();
            new ChatOptions(drawn.apply(roles.settings()), n -> o.getChildren().setAll(n), () -> {
                o.getChildren().clear();
                roles.place().closeSheet();
            }).open();
            return o;
        });
        FxWait.until("the sheet shows", () -> overlay.lookup(".chat-options") != null);
        return new Open(overlay, roles);
    }

    private static CheckBox box(StackPane overlay, String said) throws InterruptedException {
        return FxWait.fx(() -> overlay.lookupAll(".check-box").stream().map(n -> (CheckBox) n)
                .filter(b -> said.equals(b.getAccessibleText())).findFirst().orElseThrow(() -> new AssertionError("no " + said)));
    }

    private static boolean noteShown(StackPane overlay) throws InterruptedException {
        return FxWait.fx(() -> overlay.lookupAll(".label").stream().anyMatch(n -> shown(n)
                && I18n.t("chatOptions.autoSaveMineOff").equals(((Label) n).getText())));
    }

    private static void close(Open o) throws InterruptedException {
        FxWait.onFx(() -> o.overlay().getScene().getWindow().hide());
    }

    /**
     * Saving what's sent on and what I send off left the person's own photos out without a word: they thought saving
     * was broken. The core's note says so, only then, and goes with what I send turned on.
     */
    @Test
    void whileOnlyWhatOthersSendIsSavedANoteSaysMineIsnt() throws Exception {
        MockChatService svc = new MockChatService();
        Open o = open(svc);
        StackPane overlay = o.overlay();
        assertFalse(noteShown(overlay), "nothing saved: nothing to say");
        FxWait.until("the keyboard starts on the first of the core's items", () -> {
            Node f = overlay.getScene().getFocusOwner();
            return f != null && f.getProperties().containsKey(app.unichat.ui.settings.PageView.ITEM);
        });
        FxWait.onFx(box(overlay, I18n.t("chatOptions.autoSave"))::fire);
        FxWait.until("theirs saved, mine not: said", () -> noteShown(overlay));
        FxWait.onFx(box(overlay, I18n.t("chatOptions.autoSaveMine"))::fire);
        FxWait.until("mine saved too", () -> !noteShown(overlay));
        close(o);
        svc.stop();
    }

    @Test
    void savingTurnsOnWithEveryKindAndEachTurnsOffApart() throws Exception {
        MockChatService svc = new MockChatService();
        Open o = open(svc);
        StackPane overlay = o.overlay();
        String theirs = I18n.t("chatOptions.autoSave");
        String gifs = theirs + ": " + I18n.t("chatOptions.kind.GIFS");
        assertTrue(FxWait.fx(box(overlay, gifs)::isDisabled), "kinds wait for the switch");
        FxWait.onFx(box(overlay, theirs)::fire);
        FxWait.until("on: everything", () -> EnumSet.allOf(SaveKind.class).equals(svc.autoSaves(ID)));
        FxWait.until("the kinds are offered", () -> !FxWait.fx(box(overlay, gifs)::isDisabled));
        FxWait.onFx(box(overlay, gifs)::fire);
        FxWait.until("GIFs left out", () -> EnumSet.complementOf(EnumSet.of(SaveKind.GIFS)).equals(svc.autoSaves(ID)));
        assertTrue(svc.autoSaves(ID, true).isEmpty(), "what I send untouched");
        FxWait.onFx(box(overlay, theirs)::fire);
        FxWait.until("off", () -> svc.autoSaves(ID).isEmpty());
        CheckBox showMedia = box(overlay, I18n.t("chatOptions.showMedia"));
        assertTrue(FxWait.fx(showMedia::isSelected), "shown unless hidden");
        FxWait.onFx(showMedia::fire);
        FxWait.until("hidden for this chat", () -> svc.mediaHidden(ID));
        svc.setMediaHidden(ID, false).get();
        close(o);
        svc.stop();
    }

    /** Leaving is on its own tab and asks first; "Cancelar" goes back, only the second yes leaves, and the core closes the sheet. */
    @Test
    void leavingIsOnItsOwnTabAskedTwiceAndTheCoreClosesTheSheet() throws Exception {
        MockChatService svc = new MockChatService();
        AtomicInteger drawnAfter = new AtomicInteger();
        java.util.concurrent.atomic.AtomicBoolean gone = new java.util.concurrent.atomic.AtomicBoolean();
        StackPane[] at = new StackPane[1];
        // As the window's place does once the core closes the sheet: the card goes as yes is pressed; nothing is drawn after.
        Open o = open(svc, real -> (SettingsPages) java.lang.reflect.Proxy.newProxyInstance(SettingsPages.class.getClassLoader(), // NOPMD: UseProperClassLoader, the proxy lives where its interface does
                new Class<?>[]{SettingsPages.class}, (p, m, args) -> {
                    if (m.getName().equals("press") && "chat.leave.yes".equals(args[0])) {
                        at[0].getChildren().clear();
                        gone.set(true);
                    }
                    if (m.getName().equals("page") && gone.get()) drawnAfter.incrementAndGet();
                    try {
                        return m.invoke(real, args);
                    } catch (java.lang.reflect.InvocationTargetException e) {
                        throw e.getCause();
                    }
                }));
        at[0] = o.overlay();
        StackPane overlay = o.overlay();
        assertTrue(FxWait.fx(() -> overlay.lookupAll(".danger-button").stream().noneMatch(ChatOptionsUiTest::shown)),
                "not on the General tab");
        ToggleButton dangerTab = FxWait.fx(() -> overlay.lookupAll(".chip").stream().map(n -> (ToggleButton) n)
                .filter(t -> t.getText().equals(I18n.t("chatOptions.tabDanger"))).findFirst().orElseThrow());
        FxWait.onFx(dangerTab::fire);
        FxWait.until("the danger tab", () -> FxWait.fx(() -> overlay.lookupAll(".danger-button").stream().anyMatch(ChatOptionsUiTest::shown)));
        assertTrue(FxWait.fx(() -> overlay.lookupAll(".check-box").isEmpty()), "and the General options aren't there");
        Button ask = FxWait.fx(() -> overlay.lookupAll(".danger-button").stream().map(n -> (Button) n).findFirst().orElseThrow());
        assertEquals(I18n.t("info.leaveGroup"), FxWait.fx(ask::getText));
        FxWait.onFx(() -> { // as a keyboard press does: on the button with the focus
            ask.requestFocus();
            ask.fire();
        });
        Button cancel = FxWait.fx(() -> overlay.lookupAll(".secondary-button").stream().map(n -> (Button) n)
                .filter(b -> b.getText().equals(I18n.t("folders.dialog.cancel"))).findFirst().orElseThrow());
        FxWait.until("the safe answer has the keyboard", cancel::isFocused);
        FxWait.onFx(cancel::fire);
        assertNotNull(svc.chat(ID), "not left: asked, then cancelled");
        FxWait.until("the keyboard back on leaving", () -> overlay.getScene().getFocusOwner() instanceof Button b
                && b.getText().equals(I18n.t("info.leaveGroup")));
        Button again = FxWait.fx(() -> overlay.lookupAll(".danger-button").stream().map(n -> (Button) n).findFirst().orElseThrow());
        FxWait.onFx(again::fire);
        Button yes = FxWait.fx(() -> overlay.lookupAll(".danger-button").stream().map(n -> (Button) n)
                .filter(b -> b.getText().equals(I18n.t("chatOptions.leaveYesGroup"))).findFirst().orElseThrow());
        FxWait.onFx(yes::fire);
        FxWait.until("the chat is left", () -> svc.chat(ID) == null);
        assertEquals(Sheet.NONE, o.roles().place().place().sheet(), "and the core closed the sheet");
        FxWait.settled();
        assertEquals(0, drawnAfter.get(), "a sheet gone draws no page after it");
        close(o);
        svc.stop();
    }

    /** On screen: it and everything it's in visible. */
    private static boolean shown(Node n) {
        for (Node at = n; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }
}
