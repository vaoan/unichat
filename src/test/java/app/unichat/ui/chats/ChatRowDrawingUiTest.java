package app.unichat.ui.chats;

import app.unichat.api.ChatList;
import app.unichat.api.Core;
import app.unichat.api.MemoryPreferences;
import app.unichat.api.Preferences;
import app.unichat.model.Network;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A chat's row draws from the look the window holds: compact or not came from asking the core's preferences in each
 * cell's {@code updateItem}, and a core slow to answer froze the window there for a minute (2026-12-30, on Windows).
 * Here the preferences say otherwise and count being asked: the rows follow the look told and nothing is asked.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ChatRowDrawingUiTest {
    private final List<String> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
    private final Preferences before = Core.preferences();
    private @org.jspecify.annotations.Nullable Stage stage;

    @BeforeAll
    static void toolkit() throws InterruptedException {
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
    void close() throws InterruptedException {
        Core.use(before);
        app.unichat.ui.Theme.forget();
        Stage s = stage;
        if (s != null) FxWait.onFx(s::close);
    }

    /** Preferences that say {@code compact}, the look's opposite, and count every time they're asked anything. */
    private Preferences counting(boolean compact) {
        MemoryPreferences memory = new MemoryPreferences();
        memory.setCompactList(compact);
        return (Preferences) java.lang.reflect.Proxy.newProxyInstance(Thread.currentThread().getContextClassLoader(), new Class<?>[] {Preferences.class},
                (p, m, a) -> {
                    if (app.unichat.support.Drawing.now()) asked.add(m.getName()); // the stage showing may ask: not drawing
                    return m.invoke(memory, a);
                });
    }

    private static ChatList.Row row(String id) {
        return new ChatList.Row(id, ChatList.Kind.CHAT, "Ana " + id, ChatList.Picture.of("Ana", id, null, Network.TELEGRAM, true), null, "12:00",
                "hola", false, false, new ChatList.Marks(false, false, false), null, false, "Ana, hola");
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theRowsAreCompactAsTheLookHeldSaysAndDrawingAsksTheCoreNothing(boolean wanted) throws InterruptedException {
        FxWait.onFx(() -> app.unichat.ui.Theme.applyAll(app.unichat.ui.TestLooks.plain(true, wanted))); // the core's look, held
        MockChatService svc = new MockChatService(); // the core made before: only drawing is counted
        Core.use(counting(!wanted));
        ListView<ChatList.Row> list = FxWait.fx(() -> {
            ListView<ChatList.Row> l = new ListView<>(FXCollections.observableArrayList(row("!a"), row("!b")));
            l.setCellFactory(v -> new ChatRowCell(svc, r -> { }, r -> null, l));
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(l, 360, 300));
            s.show();
            stage = s;
            return l;
        });
        FxWait.settled();
        List<ChatRowCell> cells = FxWait.fx(() -> list.lookupAll(".chat-cell").stream().map(n -> (ChatRowCell) n)
                .filter(c -> c.getItem() != null).toList());
        assertEquals(2, cells.size(), "both rows drawn");
        PseudoClass compact = PseudoClass.getPseudoClass("compact");
        for (ChatRowCell c : cells) {
            assertEquals(wanted, FxWait.fx(() -> c.getPseudoClassStates().contains(compact)), "compact as the look says: " + c.getItem().id());
            assertEquals(wanted ? 4.0 : 8.0, FxWait.fx(() -> c.getPadding().getTop()), "its padding too");
        }
        assertEquals(List.of(), asked, "drawing the rows asked the core's preferences nothing");
        assertTrue(FxWait.fx(() -> cells.stream().allMatch(c -> c.getGraphic() != null)), "every row drawn");
    }
}
