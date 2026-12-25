package app.unichat.ui;

import app.unichat.ui.chats.ChatListPane;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.ListCell;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.jspecify.annotations.Nullable;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Clicking a chat opens it without JavaFX failing underneath: opening changed the list's selection while the list was
 * still telling its own listeners about the click (IndexOutOfBoundsException in ListViewBehavior).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ChatClickUiTest {
    @SuppressWarnings("NullAway.Init") // each test sets it before use
    private MockChatService svc;
    @SuppressWarnings("NullAway.Init") // each test sets it before use
    private Stage stage;
    @SuppressWarnings("NullAway.Init") // each test sets it before use
    private MainView view;
    private final List<Throwable> failures = new CopyOnWriteArrayList<>();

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
        Platform.setImplicitExit(false);
    }

    @AfterEach
    void close() throws Exception {
        FxWait.onFx(() -> {
            view.dispose(); // first: what it ends is told to the core, still there; nothing of it hears the core once its link is gone
            stage.close();
            stage.getScene().setRoot(new javafx.scene.layout.Pane());
        });
        svc.stop();
    }

    @Test
    void clickingChatsOneAfterAnotherOpensEachWithoutErrors() throws Exception {
        clickChats(false);
    }

    /** Opening an unread chat reads it, and "No leídos" drops it from the list while the click is still selecting it. */
    @Test
    void clickingAnUnreadChatUnderUnreadOnlyOpensItWithoutErrors() throws Exception {
        clickChats(true);
    }

    private void clickChats(boolean unreadOnly) throws InterruptedException {
        svc = new MockChatService();
        Scene scene = fx(() -> {
            Thread.currentThread().setUncaughtExceptionHandler((t, e) -> failures.add(e));
            stage = new Stage();
            stage.setOpacity(0);
            view = new MainView(svc, stage, () -> { }, url -> { });
            Scene sc = new Scene(view, 1100, 760);
            Theme.register(sc);
            stage.setScene(sc);
            stage.show();
            return sc;
        });
        FxWait.until("the chat list shows", () -> !scene.getRoot().lookupAll(".chat-list .list-cell").isEmpty());
        FxWait.settled();
        // A real click focuses the list first: that's when selecting a row opens its chat.
        boolean focused = fx(() -> {
            javafx.scene.Node list = scene.getRoot().lookup(".chat-list");
            list.requestFocus();
            return list.isFocused();
        });
        assertTrue(focused, "the list has the focus");
        if (unreadOnly) {
            FxWait.onFx(() -> {
                ChatListPane pane = (ChatListPane) scene.getRoot().lookup(".chat-list-pane");
                pane.show(app.unichat.api.WindowState.View.UNREAD);
            });
            FxWait.settled();
        }
        for (int i = 0; i < (unreadOnly ? 2 : 4); i++) {
            int row = i;
            String wanted = unreadOnly ? List.of("!mom:demo", "!family:demo").get(i) : null;
            String clicked = fx(() -> {
                List<ListCell<?>> cells = scene.getRoot().lookupAll(".chat-list .list-cell").stream()
                        .<ListCell<?>>map(n -> (ListCell<?>) n).filter(c -> c.getItem() instanceof app.unichat.api.ChatList.Row r && r.kind() == app.unichat.api.ChatList.Kind.CHAT
                                && plainChat(r.id())).toList();
                ListCell<?> cell = wanted == null ? cells.get(row)
                        : cells.stream().filter(c -> wanted.equals(((app.unichat.api.ChatList.Row) c.getItem()).id())).findFirst().orElseThrow();
                String id = ((app.unichat.api.ChatList.Row) cell.getItem()).id(); // the cell may show another chat once this one is read
                Event.fireEvent(cell, mouse(MouseEvent.MOUSE_PRESSED));
                Event.fireEvent(cell, mouse(MouseEvent.MOUSE_RELEASED));
                Event.fireEvent(cell, mouse(MouseEvent.MOUSE_CLICKED));
                return id;
            });
            FxWait.until("the clicked chat " + clicked + " opens", () -> clicked.equals(view.currentChatId()));
            assertEquals(clicked, fx(view::currentChatId), "the clicked chat opens");
        }
        FxWait.settled(); // whatever the clicks set off has run: an error would be in by now
        // The first one is the cause, so a rare failure says where it came from the one time it happens.
        if (!failures.isEmpty()) org.junit.jupiter.api.Assertions.fail("errors on the UI thread: " + failures, failures.getFirst());
    }

    /** A chat that opens on a click (not a server row, whose click shows its channels). */
    private boolean plainChat(String id) {
        Chat real = svc.chat(id);
        return real != null && !real.space() && svc.chats().stream().noneMatch(o -> o.spaceParents().contains(id));
    }

    private static MouseEvent mouse(javafx.event.EventType<MouseEvent> type) {
        return new MouseEvent(type, 10, 10, 10, 10, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, true, null);
    }

    private static <T extends @Nullable Object, E extends Exception> T fx(FxWait.FxCall<T, E> c) throws E, InterruptedException {
        return FxWait.fx(c);
    }
}
