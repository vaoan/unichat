package app.unichat.ui;

import app.unichat.CoreAlone;
import app.unichat.api.Welcome;
import app.unichat.api.WindowState;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowStates;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireClient;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The Java window beside its core, over the wire as a window alone speaks to it (a core in this program, the window's
 * roles through a real {@code WireClient}): closing it ends only its program, its core going ends it, "Salir" ends the
 * core, the core brings it to a chat and gives it its title. The window's program ending is a counter here.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WindowLifeUiTest {
    /** This test's window's name to the core: its own place, apart from the app's "java". */
    private static final String WINDOW = "window-life-test";

    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private MockChatService svc;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private CoreAlone core;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private WireClient client;
    @SuppressWarnings("NullAway.Init") // set by the @BeforeEach every test runs after
    private Stage stage;
    private @Nullable MainView view;
    private final AtomicInteger ended = new AtomicInteger();
    private final CountDownLatch endedOnce = new CountDownLatch(1);
    private final CountDownLatch coreQuit = new CountDownLatch(1);

    @BeforeEach
    void windowAndCore() throws Exception {
        TimelineWindow.toolkit();
        svc = new MockChatService();
        WindowStates.shared().of(WINDOW).open(null); // a place left by an earlier run opens no chat here
        core = CoreAlone.start(svc, coreQuit::countDown);
        client = core.connect(WINDOW);
        WindowState kept = client.role(CoreRoles.WINDOW, WindowState.class);
        stage = FxWait.fx(() -> {
            Stage s = new Stage();
            s.setOpacity(0);
            MainView v = new MainView(svc, s, kept, () -> { }, url -> { });
            view = v;
            Scene scene = new Scene(v, 1000, TimelineWindow.HEIGHT);
            Theme.register(scene);
            s.setScene(scene);
            s.show();
            return s;
        });
        FxWait.settled();
    }

    @AfterEach
    void closeAll() throws Exception {
        FxWait.onFx(() -> {
            MainView v = view;
            if (v != null) v.dispose();
            stage.close();
        });
        client.close();
        core.close();
        WindowStates.flushShared(); // the core's places are on disk before the next test
        app.unichat.settings.Settings.get().clearSession();
    }

    /** The window's life as the app gives it, its program's end counted. */
    private WindowLife life() throws InterruptedException {
        WindowLife life = FxWait.fx(() -> {
            WindowLife l = new WindowLife(stage, client.role(CoreRoles.WINDOW, WindowState.class), () -> view, () -> { });
            l.endOnClose(() -> {
                ended.incrementAndGet();
                endedOnce.countDown();
            });
            return l;
        });
        life.endWhenLost(client::onLost);
        life.follow();
        return life;
    }

    private Chat aChat() {
        return svc.chats().stream().filter(c -> !c.archived() && !c.space()).findFirst().orElseThrow();
    }

    /** Closing the window ends its program, once, and the core keeps where it was for the next one. */
    @Test
    void closingTheWindowEndsItsProgram() throws Exception {
        life();
        String chat = aChat().id();
        FxWait.onFx(() -> java.util.Objects.requireNonNull(view).openChatId(chat));
        FxWait.settled(); // the place told to the core, through the wire
        FxWait.onFx(() -> {
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
            stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)); // closed twice: still one end
        });
        endedOnce.await();
        FxWait.settled();
        assertEquals(1, ended.get(), "the window's program ends once");
        assertEquals(chat, WindowStates.shared().of(WINDOW).place().chatId(), "the core keeps the place");
        assertEquals(1, coreQuit.getCount(), "closing a window never ends the core");
    }

    /** The core ending (killed, crashed) ends the window instead of leaving it hanging (Review Focus 3). */
    @Test
    void theCoreGoingEndsTheWindow() throws Exception {
        life();
        core.close();
        endedOnce.await();
        FxWait.settled();
        assertEquals(1, ended.get());
    }

    /** "Salir" in the window ends the core (its quit runs), then the window, once though the core going says so too. */
    @Test
    void quittingFromTheWindowQuitsTheCore() throws Exception {
        WindowLife life = life();
        life.quit(client.role(CoreRoles.WELCOME, Welcome.class));
        coreQuit.await();
        endedOnce.await();
        core.close(); // the core's end, as its quit brings it: the window was already ending
        FxWait.settled();
        assertEquals(1, ended.get(), "the window ends once");
    }

    /** The core brings the window forward at a notice's chat (the tray, a notice's click): the chat opens. */
    @Test
    void aBringOpensTheChat() throws Exception {
        life();
        String chat = aChat().id();
        assertNull(FxWait.fx(() -> java.util.Objects.requireNonNull(view).currentChatId()), "no chat open before");
        WindowStates.shared().tellBring(WINDOW, chat);
        FxWait.until("the chat the core asked for is open", () -> chat.equals(java.util.Objects.requireNonNull(view).currentChatId()));
        assertTrue(FxWait.fx(stage::isShowing));
    }

    /** The window's title is the core's, with the unread count in it, as every window shows it. */
    @Test
    void theTitleIsTheCores() throws Exception {
        life();
        FxWait.until("the title counts what the core counts",
                () -> WindowStates.title(app.unichat.service.UnreadCount.of(svc.chats())).equals(stage.getTitle()));
    }
}
