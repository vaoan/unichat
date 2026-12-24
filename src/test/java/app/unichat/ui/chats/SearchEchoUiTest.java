package app.unichat.ui.chats;

import app.unichat.api.WindowRoles;
import app.unichat.api.WindowState;
import app.unichat.service.MockChatService;
import app.unichat.service.WindowSide;
import app.unichat.ui.FxWait;
import app.unichat.ui.KeptPlace;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The search box shows what the core's place says only when nothing typed is on its way: a place read while the latest
 * text was still going never writes the older text back over it (the core over the wire answers late).
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class SearchEchoUiTest {
    private final MockChatService svc = new MockChatService();
    private @Nullable Stage stage;

    @AfterEach
    void close() throws Exception {
        Stage s = stage;
        if (s != null) FxWait.onFx(s::close);
        svc.stop();
    }

    private static void toolkit() throws InterruptedException {
        try {
            CountDownLatch started = new CountDownLatch(1);
            javafx.application.Platform.startup(started::countDown);
            started.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started the toolkit
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void aPlaceReadWhileTheLatestTextWentNeverPutsTheOlderBack() throws Exception {
        toolkit();
        WindowRoles roles = WindowSide.roles(svc, "test-" + UUID.randomUUID());
        WindowState real = roles.place();
        // Armed, the next read of the place is a core answering late: it reads the place as it is, lets the window's
        // queue go on (held until then), and answers only once the move that empties the box (and the one after it)
        // has run.
        CountDownLatch gate = new CountDownLatch(1);
        CountDownLatch emptied = new CountDownLatch(1);
        AtomicBoolean armed = new AtomicBoolean();
        WindowState late = (WindowState) Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(),
                new Class<?>[] {WindowState.class}, (self, m, a) -> {
                    if (m.getName().equals("place") && armed.getAndSet(false)) {
                        WindowState.Place read = real.place();
                        gate.countDown();
                        emptied.await();
                        return read;
                    }
                    try {
                        return m.invoke(real, a);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                });
        KeptPlace kept = new KeptPlace(late);
        ChatListPane pane = FxWait.fx(() -> {
            ChatListPane p = new ChatListPane(svc, kept, new RowMenus(roles.list(), new AskSheet(n -> { }, () -> { }, t -> { })));
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(p, 400, 700));
            s.show();
            stage = s;
            return p;
        });
        TextField search = FxWait.fx(() -> (TextField) pane.lookup(".search-field"));
        FxWait.onFx(() -> search.setText("fam"));
        FxWait.settled();
        assertEquals("fam", real.place().search());

        kept.move(s -> await(gate)); // the window's queue waits for the read
        armed.set(true);
        String drawn = FxWait.fx(() -> {
            search.setText(""); // its move goes on the window's own thread
            kept.move(s -> emptied.countDown()); // after it, the late place answers
            pane.refresh();
            return search.getText();
        });
        assertEquals("", drawn, "the text typed last stays, never the older one back for a moment");
        FxWait.settled();
        assertEquals("", FxWait.fx(search::getText));
        assertEquals("", real.place().search(), "and it is the core's");
    }
}
