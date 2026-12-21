package app.unichat.wire;

import app.unichat.Present;
import app.unichat.api.Core;
import app.unichat.model.Chat;
import app.unichat.service.ChatService;
import app.unichat.service.MockChatService;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The app's own window over the wire: the whole service and each of the core's roles, as they are in one program. */
class RemoteCoreTest {
    @Test
    void aChatAskedThroughTheWireIsTheCoresAsItIsNow() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             WireClient client = WireClient.connect(server.address(), server.token())) {
            ChatService remote = RemoteCore.use(client).chat();
            Chat here = svc.chats().getFirst();
            Chat there = Present.of(remote.chat(here.id()));
            assertEquals(here.id(), there.id());
            assertEquals(here.title(), there.title());
            assertEquals(here.network(), there.network());
            assertEquals(here.favorite(), there.favorite());
            assertEquals(here.unreadCount(), there.unreadCount());
            assertEquals(svc.chats().size(), remote.chats().size());
            for (Chat c : svc.chats()) {
                Chat r = Present.of(remote.chat(c.id()));
                assertEquals(List.of(c.favorite(), c.archived(), c.muted(), c.group(), c.isUnread(), c.lowPriority()),
                        List.of(r.favorite(), r.archived(), r.muted(), r.group(), r.isUnread(), r.lowPriority()), c.id());
            }
            assertEquals(svc.messages(here.id()).size(), remote.messages(here.id()).size());
        }
    }

    @Test
    void theWindowAsksWhetherItIsTheDemoAndNeverLooksAtTheClass() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             WireClient client = WireClient.connect(server.address(), server.token())) {
            assertTrue(RemoteCore.use(client).chat().demo(), "the made-up chats, said by the core");
        }
    }

    /** What a session can do besides chats (older chats, its bridges) is asked for: through the wire it's a role too. */
    @Test
    void theWindowAsksForWhatTheSessionCanDoAndGetsTheCoresOwn() throws Exception {
        for (var svc : List.of(new app.unichat.service.DemoOlderChats(), new app.unichat.service.BridgeDemo(), new MockChatService())) {
            try (WireServer server = WireServer.start(CoreRoles.full(svc));
                 WireClient client = WireClient.connect(server.address(), server.token())) {
                ChatService remote = RemoteCore.use(client).chat();
                assertEquals(svc instanceof app.unichat.service.OlderChats, remote.olderChats() != null, svc.getClass().getSimpleName());
                assertEquals(svc instanceof app.unichat.service.BridgeAccess, remote.bridgeAccess() != null, svc.getClass().getSimpleName());
            }
        }
        var older = new app.unichat.service.DemoOlderChats();
        try (WireServer server = WireServer.start(CoreRoles.full(older));
             WireClient client = WireClient.connect(server.address(), server.token())) {
            var remote = Present.of(RemoteCore.use(client).chat().olderChats());
            var all = java.util.EnumSet.allOf(app.unichat.model.Network.class);
            assertEquals(older.plans(all), remote.plans(all), "called there");
        }
    }

    @Test
    void whatTheWindowChangesReachesTheCore() throws Exception {
        MockChatService svc = new MockChatService();
        try (WireServer server = WireServer.start(CoreRoles.full(svc));
             WireClient client = WireClient.connect(server.address(), server.token())) {
            ChatService remote = RemoteCore.use(client).chat();
            String id = "!family:demo";
            remote.setFavorite(id, true).get(30, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(Present.of(svc.chat(id)).favorite());
        }
    }

    @Test
    void everyRoleOfTheCoreIsTheCoresThroughTheWire() throws Exception {
        try (WireServer server = WireServer.start(CoreRoles.full(new MockChatService()));
             WireClient client = WireClient.connect(server.address(), server.token())) {
            double scale = Core.preferences().fontScale();
            RemoteCore.use(client);
            assertTrue(Proxy.isProxyClass(Core.preferences().getClass()));
            assertEquals(scale, Core.preferences().fontScale());
            assertEquals(CoreRoles.coreGetters().size(), CoreRoles.full(new MockChatService()).size() - 3, "chat, texts and saving besides");
        }
    }
}
