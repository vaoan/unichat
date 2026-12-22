package app.unichat.ui;

import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import app.unichat.wire.CoreRoles;
import app.unichat.wire.WireServer;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.web.WebView;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The whole window swapped for another made of something else (a web page: HTML and JavaScript), driving the same core
 * through the same protocol: it lists the chats, opens one, sends, and shows what the core says back.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class WebFrontUiTest {
    private final ChatService svc = new MockChatService();
    @SuppressWarnings("NullAway.Init") // set by start(), before each test
    private WireServer core;
    private @Nullable Stage stage;
    @SuppressWarnings("NullAway.Init") // set by start(), before each test
    private WebView web;

    @BeforeAll
    static void toolkit() throws InterruptedException {
        try {
            CountDownLatch up = new CountDownLatch(1);
            Platform.startup(up::countDown);
            up.await();
        } catch (IllegalStateException alreadyRunning) {
            // another UI test started it
        }
    }

    @BeforeEach
    void start() throws Exception {
        svc.start();
        core = WireServer.start(CoreRoles.window(svc, null));
        core.page("/", "app/unichat/wire/web");
        String page = core.address() + "#" + core.oneTimeCode(java.time.Duration.ofMinutes(1));
        web = FxWait.fx(() -> {
            WebView w = new WebView();
            Stage s = new Stage();
            s.setOpacity(0);
            s.setScene(new Scene(w, 900, 600));
            s.show();
            stage = s;
            w.getEngine().load(page);
            return w;
        });
        FxWait.until("the page is ready", () -> "true".equals(here("document.body.dataset.ready")));
        assertEquals(core.address().getPath(), js("location.pathname + location.hash"), "the code is gone from the address");
    }

    @AfterEach
    void stop() throws Exception {
        FxWait.onFx(() -> {
            Stage s = stage;
            if (s != null) s.close();
        });
        core.close();
        svc.stop();
    }

    /** Runs on the FX thread, where FxWait.until's conditions already are. */
    private @Nullable Object here(String script) {
        return web.getEngine().executeScript(script);
    }

    private @Nullable Object js(String script) throws InterruptedException {
        return FxWait.fx(() -> web.getEngine().executeScript(script));
    }

    @Test
    void itListsTheCoresChats() throws Exception {
        FxWait.until("every chat listed", () -> Integer.valueOf(svc.chats().size()).equals(here("document.querySelectorAll('#chats .chat').length")));
        assertEquals(svc.chats().getFirst().title(), js("document.querySelector('#chats .chat .title').textContent"));
    }

    @Test
    void aChatOpensAndWhatsSentReachesTheCoreAndComesBack() throws Exception {
        Chat first = svc.chats().getFirst();
        FxWait.until("listed", () -> !Integer.valueOf(0).equals(here("document.querySelectorAll('#chats .chat').length")));
        js("document.querySelector('#chats .chat').click()");
        FxWait.until("its messages shown", () -> Integer.valueOf(svc.messages(first.id()).size()).equals(here("document.querySelectorAll('#messages .message').length")));
        assertEquals(first.title(), js("document.getElementById('chat-title').textContent"));
        js("document.getElementById('text').value = 'hola desde la web'; document.getElementById('send').click()");
        FxWait.until("the core has it", () -> "hola desde la web".equals(svc.messages(first.id()).getLast().body()));
        FxWait.until("the page shows it, told by the core", () -> "hola desde la web".equals(here("document.querySelector('#messages .message:last-child .body').textContent")));
    }

    @Test
    void whatAStrangerWritesIsShownAsTextNeverAsMarkup() throws Exception {
        Chat first = svc.chats().getFirst();
        FxWait.until("listed", () -> !Integer.valueOf(0).equals(here("document.querySelectorAll('#chats .chat').length")));
        js("document.querySelector('#chats .chat').click()");
        var _ = svc.sendText(first.id(), "<img src=x onerror=\"document.body.dataset.owned='yes'\">", null);
        FxWait.until("shown", () -> String.valueOf(here("document.querySelector('#messages .message:last-child .body').textContent")).startsWith("<img"));
        assertEquals(0, js("document.querySelectorAll('#messages img').length"));
        assertEquals("undefined", String.valueOf(js("String(document.body.dataset.owned)")));
    }
}
