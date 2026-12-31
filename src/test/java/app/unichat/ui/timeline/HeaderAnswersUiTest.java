package app.unichat.ui.timeline;

import app.unichat.Present;
import app.unichat.model.Chat;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import app.unichat.ui.MainView;
import app.unichat.ui.Theme;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.Set;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The open chat's header is asked for off the UI thread when the core tells a change (it waited on the core there,
 * 2026-12-30), and only the latest ask's answer is drawn: answers come in any order, and an older one coming last put
 * back a typing, a star or a name gone since.
 */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class HeaderAnswersUiTest {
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

    /** A core whose next answer asked off the UI thread is the chat as it was, given only once the test lets it go. */
    private static final class Slow extends MockChatService {
        volatile @Nullable CountDownLatch holdNext;
        volatile @Nullable Chat asItWas;

        @Override public @Nullable Chat chat(String chatId) {
            CountDownLatch hold = holdNext;
            if (hold == null || !"fx-ask".equals(Thread.currentThread().getName())) return super.chat(chatId);
            holdNext = null;
            Chat was = asItWas;
            try {
                hold.await(); // let go by the test's finally; JUnit's timeout is the limit (src/test/CLAUDE.md)
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return was;
        }
    }

    @Test
    void anOlderAnswerComingLastIsntDrawn() throws Exception {
        Slow svc = new Slow();
        Stage[] stage = new Stage[1];
        MainView view = FxWait.fx(() -> {
            stage[0] = new Stage();
            stage[0].setOpacity(0);
            MainView v = new MainView(svc, stage[0], () -> { }, url -> { });
            Scene sc = new Scene(v, 1100, 760);
            Theme.register(sc);
            stage[0].setScene(sc);
            stage[0].show();
            v.openChatId("!family:demo");
            return v;
        });
        try {
            FxWait.settled(); // the core opens the chat, then the window draws it
            Chat chat = Present.of(svc.chat("!family:demo"));
            Chat was = new Chat(chat.id());
            was.setTitle(chat.title());
            was.setNetwork(chat.network());
            was.setTyping(Set.of("Laura"));
            svc.asItWas = was;
            CountDownLatch letGo = new CountDownLatch(1);
            svc.holdNext = letGo;
            try {
                FxWait.onFx(() -> view.thread().refreshHeader()); // Laura typing, its answer held back
                FxWait.until("the first ask reached the core", () -> svc.holdNext == null);
                chat.setTyping(Set.of("Pedro"));
                FxWait.onFx(() -> view.thread().refreshHeader()); // now Pedro, answered at once
                Label line = FxWait.fx(() -> (Label) view.lookup(".typing-line"));
                FxWait.until("the newer answer drawn", () -> FxWait.fx(line::getText).contains("Pedro"));
            } finally {
                letGo.countDown(); // the older answer comes now
            }
            FxWait.settled();
            Label line = FxWait.fx(() -> (Label) view.lookup(".typing-line"));
            assertEquals("Pedro está escribiendo", FxWait.fx(line::getText), "the newer kept");
        } finally {
            FxWait.onFx(() -> {
                stage[0].close();
                svc.stop();
            });
        }
    }
}
