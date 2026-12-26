package app.unichat.ui.timeline;

import app.unichat.model.Chat;
import app.unichat.model.Network;
import app.unichat.service.MockChatService;
import app.unichat.ui.FxWait;
import javafx.application.Platform;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.HBox;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** The open chat's header names the server a channel is in, as the core's timeline says, without asking for every chat. */
@EnabledIfSystemProperty(named = "unichat.uiTests", matches = "true")
class ThreadTitleUiTest {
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

    /** The demo with a Discord server and a channel in it, counting who asks for every chat. */
    private static final class OneServer extends MockChatService {
        final AtomicInteger everyChat = new AtomicInteger();
        final Chat channel = new Chat("!general:test");

        OneServer() {
            Chat server = new Chat("!server:test");
            server.setNetwork(Network.DISCORD);
            server.setSpace(true);
            server.setTitle("Servidor de prueba");
            server.setSpaceChildren(List.of(channel.id()));
            channel.setNetwork(Network.DISCORD);
            channel.setGroup(true);
            channel.setTitle("general");
            channel.setSpaceParents(Set.of(server.id()));
            chats.put(server.id(), server);
            chats.put(channel.id(), channel);
        }

        @Override public List<Chat> chats() {
            everyChat.incrementAndGet();
            return super.chats();
        }

        /** As the core answers it, where the chats are: over the wire, every chat asked for crossed it at each redraw. */
        @Override public @org.jspecify.annotations.Nullable Chat serverOf(String chatId) {
            return chats.get("!server:test");
        }
    }

    @Test
    void theServerIsTheCoresAnswerNotAWalkOverEveryChat() throws InterruptedException {
        OneServer svc = new OneServer();
        String link = FxWait.fx(() -> {
            ThreadTitle title = new ThreadTitle(svc, app.unichat.service.WindowViews.ofItsOwn(svc).timeline("title"));
            HBox row = title.row(new HBox(), () -> { }, id -> { });
            int before = svc.everyChat.get();
            title.show(svc.channel);
            title.show(svc.channel);
            assertEquals(before, svc.everyChat.get(), "the header asks for its server, never for every chat");
            return ((Hyperlink) row.lookup(".thread-server")).getText();
        });
        assertEquals("Servidor de prueba ›", link);
    }
}
