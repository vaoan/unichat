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
        ThreadTitle title = FxWait.fx(() -> new ThreadTitle(svc, app.unichat.service.WindowViews.ofItsOwn(svc).timeline("title")));
        HBox row = FxWait.fx(() -> title.row(new HBox(), () -> { }, id -> { }));
        int before = svc.everyChat.get();
        FxWait.onFx(() -> {
            title.show(svc.channel);
            title.show(svc.channel);
        });
        FxWait.settled();
        assertEquals(before, svc.everyChat.get(), "the header asks for its server, never for every chat");
        assertEquals("Servidor de prueba ›", FxWait.fx(() -> ((Hyperlink) row.lookup(".thread-server")).getText()));
    }

    /**
     * The header the core is slow to give never holds the window: it froze for a minute on Windows waiting on it
     * (2026-12-30). The chat's own name shows at once, the core's header once it answers.
     */
    @Test
    void aHeaderTheCoreIsSlowToGiveNeverHoldsTheWindow() throws InterruptedException {
        OneServer svc = new OneServer();
        CountDownLatch answer = new CountDownLatch(1);
        app.unichat.api.Timeline real = app.unichat.service.WindowViews.ofItsOwn(svc).timeline("slow-title");
        app.unichat.api.Timeline slow = app.unichat.ui.RolesWith.around(app.unichat.api.Timeline.class, real, (m, args, core) -> {
            if (!m.getName().equals("header")) return core.call();
            answer.await(); // the core stuck, as on the person's computer
            return new app.unichat.api.Timeline.Header("Del núcleo", "lo que dice el núcleo", "", null, "", "");
        });
        ThreadTitle title = FxWait.fx(() -> new ThreadTitle(svc, slow));
        HBox row = FxWait.fx(() -> title.row(new HBox(), () -> { }, id -> { }));
        try {
            FxWait.onFx(() -> title.show(svc.channel)); // returns: the window isn't held
            assertEquals("general", FxWait.fx(() -> ((javafx.scene.control.Label) row.lookup(".thread-title")).getText()),
                    "the chat's own name meanwhile");
        } finally {
            answer.countDown();
        }
        FxWait.settled();
        assertEquals("Del núcleo", FxWait.fx(() -> ((javafx.scene.control.Label) row.lookup(".thread-title")).getText()));
        assertEquals("lo que dice el núcleo", FxWait.fx(() -> ((javafx.scene.control.Label) row.lookup(".thread-subtitle")).getText()));
    }

    /** Whether the picture carries its network's badge is the core's look, held by the window: drawing asks the core nothing. */
    @Test
    void theBadgeIsTheLookTheWindowHoldsNeverAskedWhileDrawing() throws InterruptedException {
        OneServer svc = new OneServer();
        app.unichat.api.MemoryPreferences memory = new app.unichat.api.MemoryPreferences();
        memory.set("ui.networkBadges", "true");
        AtomicInteger asked = new AtomicInteger();
        app.unichat.api.Preferences counting = (app.unichat.api.Preferences) java.lang.reflect.Proxy.newProxyInstance(
                app.unichat.api.Preferences.class.getClassLoader(), new Class<?>[] {app.unichat.api.Preferences.class}, (p, m, a) -> {
                    if (m.getName().equals("showNetworkBadges")) asked.incrementAndGet();
                    return m.invoke(memory, a);
                });
        app.unichat.api.Preferences before = app.unichat.api.Core.preferences();
        app.unichat.api.Core.use(counting);
        try {
            FxWait.onFx(() -> app.unichat.ui.Theme.applyAll(app.unichat.ui.TestLooks.plain(false)));
            ThreadTitle title = FxWait.fx(() -> new ThreadTitle(svc, app.unichat.service.WindowViews.ofItsOwn(svc).timeline("badge")));
            HBox row = FxWait.fx(() -> title.row(new HBox(), () -> { }, id -> { }));
            FxWait.onFx(() -> title.show(svc.channel));
            FxWait.settled();
            assertEquals(false, FxWait.fx(() -> row.lookup(".network-badge").isVisible()), "off, as the look says (the preference says on)");
            FxWait.onFx(() -> app.unichat.ui.Theme.applyAll(app.unichat.ui.TestLooks.plain(true)));
            FxWait.onFx(() -> title.show(svc.channel));
            FxWait.settled();
            assertEquals(true, FxWait.fx(() -> row.lookup(".network-badge").isVisible()), "on once the look says so");
            assertEquals(0, asked.get(), "drawing never asked the core");
        } finally {
            app.unichat.api.Core.use(before);
            app.unichat.ui.Theme.forget();
        }
    }
}
