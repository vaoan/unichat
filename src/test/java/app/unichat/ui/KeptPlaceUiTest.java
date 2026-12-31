package app.unichat.ui;

import app.unichat.Present;
import app.unichat.api.WindowState;
import app.unichat.model.Message;
import app.unichat.service.ScriptedChatService;
import app.unichat.service.WindowStates;
import app.unichat.service.ChatFilter;
import javafx.scene.Scene;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java window keeps its place in the core ({@link WindowState}), never in itself: a window that ends and starts again
 * finds the same list, search, chat, draft and the message it was reading.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class KeptPlaceUiTest {
    private static final String CHAT = TimelineWindow.CHAT; // a favourite of the demo's
    /** The demo's Discord server. */
    private static final String SERVER = "!server:demo";

    @TempDir Path dir;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private WindowStates states;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private ScriptedChatService svc;
    /** Every window a test opened: each is disposed and taken out of its scene after it. */
    private final List<Window> opened = new ArrayList<>();

    /** One window: its stage, its scene and the view on it. */
    private record Window(Stage stage, Scene scene, MainView view) {
        TextArea input() { return (TextArea) scene.getRoot().lookup(".composer .text-area"); }
    }

    @BeforeEach
    void core() throws Exception {
        TimelineWindow.toolkit();
        states = new WindowStates(dir.resolve("windows.json"));
        svc = new ScriptedChatService();
        viewsOver(states);
        for (int i = 0; i < 40; i++) svc.sendText(CHAT, "Mensaje largo " + i + "\nsegunda línea\ntercera línea", null).get();
    }

    @AfterEach
    void closeAll() throws InterruptedException {
        for (Window w : List.copyOf(opened)) close(w);
        app.unichat.service.WindowViews.forget(svc);
        svc.stop();
        states.flush(); // its writer is done before the folder goes
    }

    /**
     * The Java window's roles in the core over {@link #states} ({@code state} is its place there): its place, its bars and
     * its list agree.
     */
    private app.unichat.api.WindowRoles roles(WindowState state) {
        app.unichat.api.WindowRoles r = app.unichat.service.WindowViews.of(svc).roles("java");
        if (!r.place().place().equals(state.place())) throw new IllegalStateException("the views are over other places");
        return r;
    }

    /** The core's views over {@code s} from now (a core started again reads its places anew). */
    private void viewsOver(WindowStates s) {
        app.unichat.service.WindowViews.start(svc, s, app.unichat.support.Later.REAL, java.time.Clock.system(java.time.ZoneId.systemDefault()));
    }

    private Window open(WindowState state) throws InterruptedException {
        Window w = FxWait.fx(() -> {
            Stage stage = new Stage();
            stage.setOpacity(0);
            MainView view = new MainView(svc, stage, roles(state), () -> { }, url -> { });
            Scene scene = new Scene(view, 1000, TimelineWindow.HEIGHT);
            Theme.register(scene);
            stage.setScene(scene);
            stage.show();
            return new Window(stage, scene, view);
        });
        opened.add(w);
        FxWait.settled();
        return w;
    }

    private void close(Window w) throws InterruptedException {
        if (!opened.remove(w)) return; // closed already
        FxWait.onFx(() -> {
            w.view.dispose();
            w.stage.close();
            w.scene.setRoot(new javafx.scene.layout.Pane());
        });
    }

    /** The message drawn at the top of {@code w}'s timeline, or null when none is. */
    private static @Nullable String topDrawn(Window w) {
        return w.view.thread().readingAt();
    }

    @Test
    void aNewWindowOpensWhereTheLastOneWas() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> {
            one.view.list().show(WindowState.View.FAVORITES);
            one.view.openChatId(CHAT);
        });
        FxWait.settled();
        FxWait.onFx(() -> one.input().setText("hola"));
        Message m = svc.messages(CHAT).get(10);
        FxWait.onFx(() -> one.view.showMessage(CHAT, m.id()));
        FxWait.settled();
        String top = Present.of(FxWait.fx(() -> topDrawn(one)));
        assertNotEquals("", top, "reading an older message, not the newest");
        close(one);
        states.flush();

        WindowStates afterRestart = new WindowStates(dir.resolve("windows.json")); // the core started again, too
        viewsOver(afterRestart);
        Window two = open(afterRestart.of("java"));
        try {
            assertEquals(ChatFilter.View.FAVORITES, FxWait.fx(() -> ChatFilter.of(two.view.list().placeProperty().get()).view()));
            assertEquals(CHAT, FxWait.fx(two.view::currentChatId));
            assertEquals("hola", FxWait.fx(() -> two.input().getText()));
            assertEquals(top, FxWait.fx(() -> topDrawn(two)), "the message read last is at the top");
        } finally {
            close(two);
            afterRestart.flush(); // its writer is done before the folder goes
        }
    }

    /** A language change builds the view again in the same window (`UnichatApp.relocalize`): where it was, scroll included. */
    @Test
    void aViewBuiltAgainInTheSameWindowIsWhereTheLastOneWas() throws Exception {
        WindowState state = states.of("java");
        Stage[] stage = new Stage[1];
        Scene[] scene = new Scene[1];
        MainView one = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            MainView v = new MainView(svc, stage[0], roles(state), () -> { }, url -> { });
            scene[0] = new Scene(v, 1000, TimelineWindow.HEIGHT);
            Theme.register(scene[0]);
            stage[0].setScene(scene[0]);
            stage[0].show();
            return v;
        });
        MainView[] two = new MainView[1];
        try {
            FxWait.settled();
            FxWait.onFx(() -> one.openChatId(CHAT));
            FxWait.settled();
            Message m = svc.messages(CHAT).get(10);
            FxWait.onFx(() -> one.showMessage(CHAT, m.id()));
            FxWait.settled();
            String top = Present.of(FxWait.fx(() -> one.thread().readingAt()));
            assertNotEquals("", top, "reading an older message");
            two[0] = FxWait.fx(() -> {
                one.dispose();
                MainView v = new MainView(svc, stage[0], roles(state), () -> { }, url -> { });
                scene[0].setRoot(v);
                return v;
            });
            FxWait.settled();
            assertEquals(CHAT, FxWait.fx(two[0]::currentChatId));
            assertEquals(top, FxWait.fx(() -> two[0].thread().readingAt()), "where it was read, not its newest");
            assertEquals(top, state.scrolled(CHAT), "and the core still has it");
        } finally {
            FxWait.onFx(() -> {
                if (two[0] != null) two[0].dispose();
                stage[0].close();
                scene[0].setRoot(new javafx.scene.layout.Pane());
            });
        }
    }

    @Test
    void theSearchAndTheUnreadListAreKept() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.command(app.unichat.api.KeyAction.VIEW_UNREAD));
        FxWait.settled();
        assertEquals(WindowState.View.UNREAD, state.place().view());
        FxWait.onFx(() -> one.view.list().focusSearch());
        FxWait.onFx(() -> ((javafx.scene.control.TextField) one.scene.getRoot().lookup(".search-field")).setText("and"));
        FxWait.settled();
        assertEquals("and", state.place().search());
        close(one);
        Window two = open(state);
        ChatFilter f = FxWait.fx(() -> ChatFilter.of(two.view.list().placeProperty().get()));
        assertEquals(ChatFilter.View.INBOX, f.view());
        assertTrue(f.unreadOnly(), "the unread list");
        assertEquals("and", f.query());
    }

    /** A chat kept that this session doesn't have (the demo's, or one gone meanwhile) opens nothing and says nothing. */
    @Test
    void aChatTheSessionDoesntHaveOpensNothing() throws Exception {
        WindowState state = states.of("java");
        state.open("!not-in-this-session:demo");
        Window one = open(state);
        assertNull(FxWait.fx(one.view::currentChatId));
        assertFalse(FxWait.fx(() -> one.scene.getRoot().lookup(".toast").isVisible()), "no \"opening the chat…\" notice");
    }

    @Test
    void theFoldersAreKept() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.list().showFolders());
        FxWait.settled();
        assertEquals(WindowState.View.FOLDERS, state.place().view());
        close(one);
        Window two = open(state);
        assertTrue(FxWait.fx(() -> two.view.list().foldersOpen()));
    }

    /** The network chosen in the rail and the server open over the list are the core's too, as the list is. */
    @Test
    void theNetworkAndTheServerOpenAreKept() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.list().showNetwork(app.unichat.model.Network.DISCORD, null));
        FxWait.onFx(() -> one.view.list().showSpace(SERVER));
        FxWait.settled();
        assertEquals(app.unichat.model.Network.DISCORD, state.place().network());
        assertEquals(SERVER, state.place().spaceId());
        close(one);
        Window two = open(state);
        assertEquals(app.unichat.model.Network.DISCORD, FxWait.fx(() -> ChatFilter.of(two.view.list().placeProperty().get()).network()));
        assertTrue(FxWait.fx(() -> two.view.list().spaceOpen()), "the server open again");
        FxWait.onFx(() -> two.view.list().showNetwork(null, null));
        FxWait.settled();
        assertNull(state.place().spaceId(), "the inbox again: out of the server");
        assertNull(state.place().network());
    }

    /** A folder open is kept; one deleted while the window was away opens its names instead, and the core hears it. */
    @Test
    void aFolderOpenIsKeptAndOneGoneIsLetGo() throws Exception {
        String folder = svc.createFolder("Trabajo");
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.showFolders("Trabajo"));
        FxWait.settled();
        assertEquals(WindowState.View.FOLDERS, state.place().view());
        assertEquals(folder, state.place().folderId());
        close(one);
        Window two = open(state);
        assertEquals("Trabajo", FxWait.fx(() -> ((javafx.scene.control.Label) Present.of(two.scene.getRoot().lookup(".folder-title"))).getText()));
        assertTrue(FxWait.fx(() -> shown(Present.of(two.scene.getRoot().lookup(".folder-title")))), "inside the folder");
        close(two);
        svc.deleteFolder(folder);
        Window three = open(state);
        assertTrue(FxWait.fx(() -> three.view.list().foldersOpen()), "among the folders still");
        assertNull(state.place().folderId(), "the core let the folder go");
    }

    /** Whether {@code n} and every node it's in are visible. */
    private static boolean shown(javafx.scene.Node n) {
        for (javafx.scene.Node at = n; at != null; at = at.getParent()) {
            if (!at.isVisible()) return false;
        }
        return true;
    }

    @Test
    void aChatOpensWhereTheOtherComputerLeftItOnce() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        Message m = svc.messages(CHAT).get(10);
        states.placeCame("telegram:1", null, "\"newest\"", CHAT, m.id()); // the cloud brought where the person left it on their other computer
        FxWait.onFx(() -> one.view.openChatId(CHAT));
        FxWait.settled();
        assertEquals(m.id(), FxWait.fx(() -> topDrawn(one)), "where it was left on the other computer");
        String other = svc.chats().stream().map(app.unichat.model.Chat::id).filter(id -> !id.equals(CHAT)).findFirst().orElseThrow();
        FxWait.onFx(() -> one.view.openChatId(other));
        FxWait.settled();
        FxWait.onFx(() -> one.view.openChatId(CHAT));
        FxWait.settled();
        assertEquals("", FxWait.fx(() -> topDrawn(one)), "opened again, at its newest as any chat opens: given once");
        assertEquals("", state.openedAt(CHAT));
    }

    @Test
    void closingTheChatKeepsNone() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.openChatId(CHAT));
        FxWait.settled();
        assertEquals(CHAT, state.place().chatId());
        svc.leaveChat(CHAT).get(); // gone from the core: the window shows none
        FxWait.until("no chat open", () -> one.view.currentChatId() == null);
        FxWait.settled();
        assertNull(state.place().chatId());
    }

    /** Losing the focus while open is {@code KeptPlaceTest}'s: a headless window never loses it. */
    @Test
    void theWindowTellsTheCoreItsFocus() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> {
            one.view.openChatId(CHAT);
            one.stage.requestFocus();
        });
        FxWait.settled();
        assertTrue(FxWait.fx(one.stage::isFocused), "the window has the focus, as the person reading");
        assertTrue(states.viewing(CHAT), "the core knows the chat is being read");
        assertEquals("java", states.focusedLast());
        assertFalse(states.canNotify("java"), "the computer shows the Java window's notices");
        close(one);
        assertFalse(states.viewing(CHAT), "a window that went reads nothing");
    }

    @Test
    void aDraftIsTheCoresAcrossWindows() throws Exception {
        WindowState state = states.of("java");
        Window one = open(state);
        FxWait.onFx(() -> one.view.openChatId(CHAT));
        FxWait.settled();
        FxWait.onFx(() -> one.input().setText("mañana voy"));
        FxWait.until("typed is the core's", () -> "mañana voy".equals(states.of("web").draft(CHAT)));
        close(one);
        states.of("web").setDraft(CHAT, "escrito en el navegador");
        Window two = open(state);
        FxWait.onFx(() -> two.view.openChatId(CHAT));
        FxWait.settled();
        assertEquals("escrito en el navegador", FxWait.fx(() -> two.input().getText()));
        FxWait.onFx(() -> two.input().setText(""));
        FxWait.until("an emptied box lets the draft go", () -> states.of("web").draft(CHAT).isEmpty());
        assertNotEquals("mañana voy", state.draft(CHAT));
    }
}
