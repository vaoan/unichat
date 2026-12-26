package app.unichat.ui;

import app.unichat.api.WindowRoles;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowSide;
import app.unichat.service.WindowViews;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a window does once the chat it asked for is shown (a notice's jump to its message) ends when the core moves on. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ExpectedChatUiTest {
    private final MockChatService svc = new MockChatService();
    @SuppressWarnings("NullAway.Init") // the test sets it before use
    private Stage stage;

    @BeforeAll
    static void toolkit() throws Exception {
        try {
            CountDownLatch started = new CountDownLatch(1);
            Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> stage.close());
        WindowViews.forget(svc);
        svc.stop();
    }

    /** A window of the test's own in the core, its places in memory. */
    private WindowRoles roles() {
        WindowViews.ofItsOwn(svc);
        return WindowSide.roles(svc, "expected-" + java.util.UUID.randomUUID());
    }

    private MainView open(WindowRoles roles) throws InterruptedException {
        return FxWait.fx(() -> {
            stage = new Stage();
            MainView v = new MainView(svc, stage, roles, () -> { }, url -> { });
            stage.setScene(new Scene(v, 1000, 700));
            stage.setOpacity(0);
            stage.show();
            return v;
        });
    }

    /**
     * A notice's chat that never came (the core said it's slow and let the wait go), then other chats shown: when that chat
     * is shown later, by any way, the old jump to its message doesn't run by surprise.
     */
    @Test
    void whatWasAskedEndsOnceThePlaceShowsAnotherChat() throws Exception {
        WindowRoles roles = roles();
        MainView view = open(roles);
        AtomicInteger jumped = new AtomicInteger();
        FxWait.onFx(() -> view.expect("!mom:demo", jumped::incrementAndGet)); // as openChatId asks, its chat not shown yet
        roles.place().open("!family:demo"); // the core moved on (its wait ended), to another chat
        FxWait.until("the other chat shown", () -> "!family:demo".equals(view.currentChatId()));
        roles.place().open("!mom:demo"); // shown later, not as that ask
        FxWait.until("that chat shown", () -> "!mom:demo".equals(view.currentChatId()));
        FxWait.settled();
        assertEquals(0, jumped.get(), "the old ask ended when the place showed another chat");
    }

    /** Shown as asked, what was to follow runs, once. */
    @Test
    void whatWasAskedRunsOnceItsChatIsShown() throws Exception {
        WindowRoles roles = roles();
        MainView view = open(roles);
        AtomicInteger jumped = new AtomicInteger();
        FxWait.onFx(() -> view.openChatId("!mom:demo", jumped::incrementAndGet));
        FxWait.until("the chat shown", () -> "!mom:demo".equals(view.currentChatId()));
        FxWait.settled();
        assertEquals(1, jumped.get());
    }
}
